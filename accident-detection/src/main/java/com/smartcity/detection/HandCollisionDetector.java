package com.smartcity.detection;

import org.opencv.core.*;
import org.opencv.imgproc.Imgproc;
import org.opencv.video.Video;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;

/**
 * Specialized detector for hand-to-hand and hand-to-object collisions.
 * Fuses model detection with optical flow motion analysis for robust hand collision detection.
 */
public class HandCollisionDetector {
    private static final Logger logger = LoggerFactory.getLogger(HandCollisionDetector.class);
    
    // Configurable thresholds
    private double handIouThreshold;
    private double handMotionThreshold;
    private int handMinConsecFrames;
    private int cooldownFrames;
    
    // Tracking state
    private Map<Integer, TrackedHand> trackedHands;
    private List<CollisionCandidate> collisionCandidates;
    private Map<String, Long> eventCooldowns;
    private int nextHandId;
    
    // Previous frame for optical flow
    private Mat prevGray;
    private MatOfPoint2f prevPoints;
    
    // Constants
    private static final double MAX_TRACK_DISTANCE = 100.0; // pixels
    private static final int MAX_HISTORY_FRAMES = 10;
    
    public HandCollisionDetector(double handIouThreshold, double handMotionThreshold, 
                                  int handMinConsecFrames, int cooldownFrames) {
        this.handIouThreshold = handIouThreshold;
        this.handMotionThreshold = handMotionThreshold;
        this.handMinConsecFrames = handMinConsecFrames;
        this.cooldownFrames = cooldownFrames;
        
        this.trackedHands = new HashMap<>();
        this.collisionCandidates = new ArrayList<>();
        this.eventCooldowns = new HashMap<>();
        this.nextHandId = 0;
        
        this.prevGray = new Mat();
    }
    
    /**
     * Update hand tracking and check for collisions.
     * 
     * @param detections List of detected objects (hands and other objects)
     * @param frame Current frame (BGR)
     * @param frameIndex Current frame index
     * @param timestamp Frame timestamp
     * @return Optional HandCollisionEvent if collision detected
     */
    public Optional<HandCollisionEvent> updateAndCheck(List<DetectedObject> detections, 
                                                       Mat frame, long frameIndex, long timestamp) {
        // Filter hand detections
        List<DetectedObject> handDetections = new ArrayList<>();
        for (DetectedObject obj : detections) {
            if ("hand".equalsIgnoreCase(obj.label) && obj.confidence >= 0.35) {
                handDetections.add(obj);
            }
        }
        
        // Convert to grayscale for optical flow
        Mat gray = new Mat();
        Imgproc.cvtColor(frame, gray, Imgproc.COLOR_BGR2GRAY);
        
        // Compute optical flow for existing hands
        if (!prevGray.empty() && !handDetections.isEmpty()) {
            computeOpticalFlow(gray);
        }
        
        // Update tracking
        updateTracking(handDetections, frameIndex);
        
        // Detect collisions
        Optional<HandCollisionEvent> event = detectCollisions(frame, frameIndex, timestamp);
        
        // Update previous frame
        gray.copyTo(prevGray);
        
        // Cleanup old cooldowns
        cleanupCooldowns(frameIndex);
        
        gray.release();
        
        return event;
    }
    
    private void computeOpticalFlow(Mat currentGray) {
        if (prevPoints == null || prevPoints.empty()) {
            return;
        }
        
        try {
            MatOfPoint2f nextPoints = new MatOfPoint2f();
            MatOfByte status = new MatOfByte();
            MatOfFloat err = new MatOfFloat();
            
            Video.calcOpticalFlowPyrLK(prevGray, currentGray, prevPoints, nextPoints, 
                                       status, err);
            
            // Update tracked hands with flow vectors
            byte[] statusArray = status.toArray();
            Point[] prevPointsArray = prevPoints.toArray();
            Point[] nextPointsArray = nextPoints.toArray();
            
            int idx = 0;
            for (TrackedHand hand : trackedHands.values()) {
                if (idx < statusArray.length && statusArray[idx] == 1) {
                    Point flowVector = new Point(
                        nextPointsArray[idx].x - prevPointsArray[idx].x,
                        nextPointsArray[idx].y - prevPointsArray[idx].y
                    );
                    hand.setFlowVector(flowVector);
                }
                idx++;
            }
            
            nextPoints.release();
            status.release();
            err.release();
        } catch (Exception e) {
            logger.warn("Optical flow computation failed: {}", e.getMessage());
        }
    }
    
    private void updateTracking(List<DetectedObject> detections, long frameIndex) {
        // Match detections to existing tracks
        Map<Integer, TrackedHand> newTracks = new HashMap<>();
        Set<Integer> matchedDetections = new HashSet<>();
        
        // Try to match with existing tracks
        for (Map.Entry<Integer, TrackedHand> entry : trackedHands.entrySet()) {
            TrackedHand track = entry.getValue();
            int bestMatchIdx = -1;
            double bestMatchDist = Double.MAX_VALUE;
            
            for (int i = 0; i < detections.size(); i++) {
                if (matchedDetections.contains(i)) continue;
                
                DetectedObject det = detections.get(i);
                double dist = track.distanceTo(det.bbox);
                
                if (dist < MAX_TRACK_DISTANCE && dist < bestMatchDist) {
                    bestMatchDist = dist;
                    bestMatchIdx = i;
                }
            }
            
            if (bestMatchIdx >= 0) {
                // Update existing track
                track.update(detections.get(bestMatchIdx), frameIndex);
                newTracks.put(entry.getKey(), track);
                matchedDetections.add(bestMatchIdx);
            }
        }
        
        // Create new tracks for unmatched detections
        for (int i = 0; i < detections.size(); i++) {
            if (!matchedDetections.contains(i)) {
                TrackedHand newTrack = new TrackedHand(nextHandId++, detections.get(i), frameIndex);
                newTracks.put(newTrack.id, newTrack);
            }
        }
        
        trackedHands = newTracks;
        
        // Update points for optical flow
        updateOpticalFlowPoints();
    }
    
    private void updateOpticalFlowPoints() {
        List<Point> points = new ArrayList<>();
        for (TrackedHand hand : trackedHands.values()) {
            // Use centroid of bbox for optical flow
            Rect bbox = hand.getCurrentBbox();
            Point centroid = new Point(bbox.x + bbox.width / 2.0, bbox.y + bbox.height / 2.0);
            points.add(centroid);
        }
        
        if (!points.isEmpty()) {
            prevPoints = new MatOfPoint2f();
            prevPoints.fromList(points);
        }
    }
    
    private Optional<HandCollisionEvent> detectCollisions(Mat frame, long frameIndex, long timestamp) {
        // Update collision candidates
        List<CollisionCandidate> activeCandidates = new ArrayList<>();
        
        // Check all pairs of tracked hands
        List<TrackedHand> handList = new ArrayList<>(trackedHands.values());
        
        for (int i = 0; i < handList.size(); i++) {
            for (int j = i + 1; j < handList.size(); j++) {
                TrackedHand handA = handList.get(i);
                TrackedHand handB = handList.get(j);
                
                // Check IOU
                double iou = calculateIOU(handA.getCurrentBbox(), handB.getCurrentBbox());
                
                // Check relative motion
                double relativeMotion = handA.relativeMotionTo(handB);
                
                // Check if collision candidate
                boolean isCollision = (iou >= handIouThreshold) || 
                                     (iou > 0 && relativeMotion >= handMotionThreshold);
                
                if (isCollision) {
                    // Find or create collision candidate
                    CollisionCandidate candidate = findCandidate(handA.id, handB.id);
                    if (candidate == null) {
                        candidate = new CollisionCandidate(handA.id, handB.id, frameIndex);
                        collisionCandidates.add(candidate);
                    }
                    
                    candidate.update(frameIndex, iou, relativeMotion);
                    activeCandidates.add(candidate);
                    
                    // Check if validated
                    if (candidate.consecutiveFrames >= handMinConsecFrames) {
                        String eventKey = generateEventKey(handA.id, handB.id);
                        
                        // Check cooldown
                        if (!isInCooldown(eventKey, frameIndex)) {
                            // Collision confirmed!
                            eventCooldowns.put(eventKey, frameIndex);
                            
                            return Optional.of(new HandCollisionEvent(
                                handA, handB, iou, relativeMotion, 
                                frameIndex, timestamp, extractHandRegion(frame, handA, handB)
                            ));
                        }
                    }
                }
            }
        }
        
        // Keep only active candidates
        collisionCandidates = activeCandidates;
        
        return Optional.empty();
    }
    
    private CollisionCandidate findCandidate(int idA, int idB) {
        for (CollisionCandidate c : collisionCandidates) {
            if ((c.handIdA == idA && c.handIdB == idB) || 
                (c.handIdA == idB && c.handIdB == idA)) {
                return c;
            }
        }
        return null;
    }
    
    private String generateEventKey(int idA, int idB) {
        int min = Math.min(idA, idB);
        int max = Math.max(idA, idB);
        return min + "-" + max;
    }
    
    private boolean isInCooldown(String eventKey, long frameIndex) {
        Long lastFrame = eventCooldowns.get(eventKey);
        return lastFrame != null && (frameIndex - lastFrame) < cooldownFrames;
    }
    
    private void cleanupCooldowns(long currentFrame) {
        eventCooldowns.entrySet().removeIf(
            entry -> (currentFrame - entry.getValue()) >= cooldownFrames
        );
    }
    
    private double calculateIOU(Rect r1, Rect r2) {
        int x1 = Math.max(r1.x, r2.x);
        int y1 = Math.max(r1.y, r2.y);
        int x2 = Math.min(r1.x + r1.width, r2.x + r2.width);
        int y2 = Math.min(r1.y + r1.height, r2.y + r2.height);
        
        double intersectionArea = Math.max(0, x2 - x1) * Math.max(0, y2 - y1);
        double unionArea = r1.area() + r2.area() - intersectionArea;
        
        return unionArea > 0 ? intersectionArea / unionArea : 0.0;
    }
    
    private Mat extractHandRegion(Mat frame, TrackedHand handA, TrackedHand handB) {
        // Get combined bbox
        Rect bboxA = handA.getCurrentBbox();
        Rect bboxB = handB.getCurrentBbox();
        
        int x = Math.min(bboxA.x, bboxB.x);
        int y = Math.min(bboxA.y, bboxB.y);
        int x2 = Math.max(bboxA.x + bboxA.width, bboxB.x + bboxB.width);
        int y2 = Math.max(bboxA.y + bboxA.height, bboxB.y + bboxB.height);
        
        // Add padding
        int padding = 20;
        x = Math.max(0, x - padding);
        y = Math.max(0, y - padding);
        x2 = Math.min(frame.cols(), x2 + padding);
        y2 = Math.min(frame.rows(), y2 + padding);
        
        Rect region = new Rect(x, y, x2 - x, y2 - y);
        return new Mat(frame, region).clone();
    }
    
    /**
     * Multi-scale re-check for low-confidence hands.
     * Crops region around potential collision, upscales, and re-runs detection.
     */
    public Mat createUpscaledRegion(Mat frame, Rect region, double scaleFactor) {
        Mat cropped = new Mat(frame, region);
        Mat upscaled = new Mat();
        
        Size newSize = new Size(cropped.cols() * scaleFactor, cropped.rows() * scaleFactor);
        Imgproc.resize(cropped, upscaled, newSize, 0, 0, Imgproc.INTER_CUBIC);
        
        cropped.release();
        return upscaled;
    }
    
    public void reset() {
        trackedHands.clear();
        collisionCandidates.clear();
        eventCooldowns.clear();
        prevGray.release();
        prevGray = new Mat();
        if (prevPoints != null) {
            prevPoints.release();
            prevPoints = null;
        }
    }
    
    // Getters for configuration
    public Map<Integer, TrackedHand> getTrackedHands() {
        return new HashMap<>(trackedHands);
    }
    
    public void setHandIouThreshold(double threshold) {
        this.handIouThreshold = threshold;
    }
    
    public void setHandMotionThreshold(double threshold) {
        this.handMotionThreshold = threshold;
    }
    
    public void setHandMinConsecFrames(int frames) {
        this.handMinConsecFrames = frames;
    }
    
    // Inner classes
    public static class TrackedHand {
        int id;
        Rect currentBbox;
        String label;
        double confidence;
        long lastUpdateFrame;
        List<Point> centroids; // History of centroids
        Point flowVector; // Optical flow vector
        
        public TrackedHand(int id, DetectedObject detection, long frameIndex) {
            this.id = id;
            this.currentBbox = detection.bbox;
            this.label = detection.label;
            this.confidence = detection.confidence;
            this.lastUpdateFrame = frameIndex;
            this.centroids = new ArrayList<>();
            this.flowVector = new Point(0, 0);
            
            addCentroid();
        }
        
        public void update(DetectedObject detection, long frameIndex) {
            this.currentBbox = detection.bbox;
            this.label = detection.label;
            this.confidence = detection.confidence;
            this.lastUpdateFrame = frameIndex;
            
            addCentroid();
        }
        
        private void addCentroid() {
            Point centroid = new Point(
                currentBbox.x + currentBbox.width / 2.0,
                currentBbox.y + currentBbox.height / 2.0
            );
            centroids.add(centroid);
            
            if (centroids.size() > MAX_HISTORY_FRAMES) {
                centroids.remove(0);
            }
        }
        
        // Getters
        public int getId() { return id; }
        public Rect getCurrentBbox() { return currentBbox; }
        public String getLabel() { return label; }
        public double getConfidence() { return confidence; }
        public long getLastUpdateFrame() { return lastUpdateFrame; }
        
        public double distanceTo(Rect bbox) {
            Point thisCentroid = new Point(
                currentBbox.x + currentBbox.width / 2.0,
                currentBbox.y + currentBbox.height / 2.0
            );
            Point otherCentroid = new Point(
                bbox.x + bbox.width / 2.0,
                bbox.y + bbox.height / 2.0
            );
            
            double dx = thisCentroid.x - otherCentroid.x;
            double dy = thisCentroid.y - otherCentroid.y;
            return Math.sqrt(dx * dx + dy * dy);
        }
        
        public double relativeMotionTo(TrackedHand other) {
            // Use flow vectors if available
            if (flowVector != null && other.flowVector != null) {
                double dx = flowVector.x - other.flowVector.x;
                double dy = flowVector.y - other.flowVector.y;
                return Math.sqrt(dx * dx + dy * dy);
            }
            
            // Fallback to centroid velocity
            Point thisVel = getVelocity();
            Point otherVel = other.getVelocity();
            
            if (thisVel != null && otherVel != null) {
                double dx = thisVel.x - otherVel.x;
                double dy = thisVel.y - otherVel.y;
                return Math.sqrt(dx * dx + dy * dy);
            }
            
            return 0.0;
        }
        
        private Point getVelocity() {
            if (centroids.size() < 2) {
                return null;
            }
            
            Point current = centroids.get(centroids.size() - 1);
            Point previous = centroids.get(centroids.size() - 2);
            
            return new Point(current.x - previous.x, current.y - previous.y);
        }
        
        public void setFlowVector(Point flowVector) {
            this.flowVector = flowVector;
        }
    }
    
    private static class CollisionCandidate {
        int handIdA;
        int handIdB;
        long startFrame;
        long lastUpdateFrame;
        int consecutiveFrames;
        double maxIou;
        double maxRelativeMotion;
        
        public CollisionCandidate(int handIdA, int handIdB, long frameIndex) {
            this.handIdA = handIdA;
            this.handIdB = handIdB;
            this.startFrame = frameIndex;
            this.lastUpdateFrame = frameIndex;
            this.consecutiveFrames = 1;
            this.maxIou = 0;
            this.maxRelativeMotion = 0;
        }
        
        public void update(long frameIndex, double iou, double relativeMotion) {
            if (frameIndex == lastUpdateFrame + 1) {
                consecutiveFrames++;
            } else {
                consecutiveFrames = 1;
                startFrame = frameIndex;
            }
            
            lastUpdateFrame = frameIndex;
            maxIou = Math.max(maxIou, iou);
            maxRelativeMotion = Math.max(maxRelativeMotion, relativeMotion);
        }
    }
    
    public static class HandCollisionEvent {
        public final TrackedHand handA;
        public final TrackedHand handB;
        public final double iou;
        public final double relativeMotion;
        public final long frameIndex;
        public final long timestamp;
        public final Mat regionImage;
        
        public HandCollisionEvent(TrackedHand handA, TrackedHand handB, double iou, 
                                  double relativeMotion, long frameIndex, long timestamp, 
                                  Mat regionImage) {
            this.handA = handA;
            this.handB = handB;
            this.iou = iou;
            this.relativeMotion = relativeMotion;
            this.frameIndex = frameIndex;
            this.timestamp = timestamp;
            this.regionImage = regionImage;
        }
    }
    
    public static class DetectedObject {
        public final String label;
        public final double confidence;
        public final Rect bbox;
        public final int id;
        
        public DetectedObject(int id, String label, double confidence, Rect bbox) {
            this.id = id;
            this.label = label;
            this.confidence = confidence;
            this.bbox = bbox;
        }
    }
}
