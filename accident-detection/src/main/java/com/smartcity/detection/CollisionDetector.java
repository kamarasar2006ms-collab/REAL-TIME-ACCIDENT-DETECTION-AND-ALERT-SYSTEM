package com.smartcity.detection;

import com.smartcity.model.DetectedEvent;
import org.opencv.core.*;
import org.opencv.imgproc.Imgproc;
import org.opencv.video.BackgroundSubtractorMOG2;
import org.opencv.video.Video;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;

/**
 * Heuristic-based collision detection using background subtraction, contour detection,
 * and trajectory analysis. Uses MOG2 background subtractor and frame differencing.
 * 
 * Configurable thresholds:
 * - MIN_CONTOUR_AREA: Minimum area for a contour to be considered (reduces noise)
 * - IOU_THRESHOLD: Intersection over Union threshold for box overlap detection (0.0-1.0)
 * - VELOCITY_THRESHOLD: Minimum pixel/frame velocity change to indicate collision
 * - CONSECUTIVE_FRAMES: Number of consecutive frames overlap must occur for valid detection
 * - MAX_DISTANCE_TRACK: Maximum distance between frames to link same object
 */
public class CollisionDetector {
    private static final Logger logger = LoggerFactory.getLogger(CollisionDetector.class);
    
    // Configurable thresholds - tune these to adjust false positive rate
    private double minContourArea = 500.0;           // Min area to filter small noise
    private double iouThreshold = 0.3;               // IOU threshold for overlap (lower = more sensitive)
    private double velocityThreshold = 15.0;         // Min velocity change (pixels/frame)
    private int consecutiveFramesRequired = 3;        // Frames with overlap needed for detection
    private double maxDistanceTrack = 100.0;         // Max distance for object tracking
    
    private BackgroundSubtractorMOG2 backgroundSubtractor;
    private Map<Integer, List<TrackedObject>> objectHistory;
    private int currentFrameNumber;
    private List<CollisionCandidate> collisionCandidates;
    
    public CollisionDetector() {
        this.backgroundSubtractor = Video.createBackgroundSubtractorMOG2();
        this.objectHistory = new HashMap<>();
        this.collisionCandidates = new ArrayList<>();
        this.currentFrameNumber = 0;
    }
    
    /**
     * Process a frame and detect potential collisions.
     * 
     * @param frame Input frame (BGR Mat)
     * @param frameNumber Frame index in video
     * @return List of detected collision events (may be empty)
     */
    public List<DetectedEvent> processFrame(Mat frame, int frameNumber) {
        this.currentFrameNumber = frameNumber;
        List<DetectedEvent> detectedEvents = new ArrayList<>();
        
        // Apply background subtraction
        Mat fgMask = new Mat();
        backgroundSubtractor.apply(frame, fgMask);
        
        // Morphological operations to reduce noise
        Mat kernel = Imgproc.getStructuringElement(Imgproc.MORPH_ELLIPSE, new Size(5, 5));
        Imgproc.morphologyEx(fgMask, fgMask, Imgproc.MORPH_OPEN, kernel);
        Imgproc.morphologyEx(fgMask, fgMask, Imgproc.MORPH_CLOSE, kernel);
        
        // Find contours
        List<MatOfPoint> contours = new ArrayList<>();
        Mat hierarchy = new Mat();
        Imgproc.findContours(fgMask, contours, hierarchy, Imgproc.RETR_EXTERNAL, Imgproc.CHAIN_APPROX_SIMPLE);
        
        // Extract bounding boxes from contours
        List<Rect> boundingBoxes = new ArrayList<>();
        for (MatOfPoint contour : contours) {
            double area = Imgproc.contourArea(contour);
            if (area > minContourArea) {
                Rect rect = Imgproc.boundingRect(contour);
                boundingBoxes.add(rect);
            }
        }
        
        // Track objects and detect collisions
        List<TrackedObject> trackedObjects = trackObjects(boundingBoxes, frameNumber);
        objectHistory.put(frameNumber, trackedObjects);
        
        // Check for collisions (overlap + velocity change)
        detectedEvents.addAll(detectCollisions(trackedObjects, frameNumber));
        
        // Cleanup old history (keep last 30 frames for trajectory analysis)
        cleanupHistory(frameNumber, 30);
        
        // Release resources
        fgMask.release();
        kernel.release();
        hierarchy.release();
        
        return detectedEvents;
    }
    
    /**
     * Track objects across frames using distance-based matching.
     */
    private List<TrackedObject> trackObjects(List<Rect> boundingBoxes, int frameNumber) {
        List<TrackedObject> trackedObjects = new ArrayList<>();
        List<TrackedObject> previousObjects = objectHistory.getOrDefault(frameNumber - 1, new ArrayList<>());
        
        for (Rect box : boundingBoxes) {
            TrackedObject tracked = matchToPreviousObject(box, previousObjects);
            if (tracked == null) {
                tracked = new TrackedObject(box, frameNumber);
            } else {
                tracked.update(box, frameNumber);
            }
            trackedObjects.add(tracked);
        }
        
        return trackedObjects;
    }
    
    /**
     * Match current bounding box to previous frame's object using distance.
     */
    private TrackedObject matchToPreviousObject(Rect currentBox, List<TrackedObject> previousObjects) {
        Point currentCenter = new Point(currentBox.x + currentBox.width / 2.0, 
                                       currentBox.y + currentBox.height / 2.0);
        
        TrackedObject bestMatch = null;
        double minDistance = maxDistanceTrack;
        
        for (TrackedObject obj : previousObjects) {
            Point prevCenter = obj.getCenter();
            double distance = Math.sqrt(Math.pow(currentCenter.x - prevCenter.x, 2) + 
                                       Math.pow(currentCenter.y - prevCenter.y, 2));
            
            if (distance < minDistance) {
                minDistance = distance;
                bestMatch = obj;
            }
        }
        
        return bestMatch;
    }
    
    /**
     * Detect collisions based on bounding box overlap and velocity changes.
     */
    private List<DetectedEvent> detectCollisions(List<TrackedObject> trackedObjects, int frameNumber) {
        List<DetectedEvent> events = new ArrayList<>();
        
        // Check all pairs of objects for overlap
        for (int i = 0; i < trackedObjects.size(); i++) {
            for (int j = i + 1; j < trackedObjects.size(); j++) {
                TrackedObject obj1 = trackedObjects.get(i);
                TrackedObject obj2 = trackedObjects.get(j);
                
                double iou = calculateIOU(obj1.getBoundingBox(), obj2.getBoundingBox());
                
                if (iou > iouThreshold) {
                    // Check velocity change (sudden deceleration or direction change)
                    double velocityChange = calculateVelocityChange(obj1, obj2);
                    
                    if (velocityChange > velocityThreshold) {
                        // Potential collision - validate with consecutive frame check
                        CollisionCandidate candidate = findOrCreateCandidate(obj1, obj2);
                        candidate.incrementOverlapCount(frameNumber);
                        
                        if (candidate.getOverlapCount() >= consecutiveFramesRequired) {
                            // Confirmed collision
                            DetectedEvent event = createCollisionEvent(obj1, obj2, frameNumber, iou);
                            events.add(event);
                            logger.info("Heuristic collision detected at frame {}: IOU={}, velocityChange={}", 
                                      frameNumber, iou, velocityChange);
                            
                            // Remove candidate to avoid duplicate detection
                            collisionCandidates.remove(candidate);
                        }
                    }
                }
            }
        }
        
        // Cleanup old candidates
        collisionCandidates.removeIf(c -> (frameNumber - c.getLastFrame()) > consecutiveFramesRequired * 2);
        
        return events;
    }
    
    /**
     * Calculate Intersection over Union (IOU) for two rectangles.
     */
    private double calculateIOU(Rect rect1, Rect rect2) {
        int x1 = Math.max(rect1.x, rect2.x);
        int y1 = Math.max(rect1.y, rect2.y);
        int x2 = Math.min(rect1.x + rect1.width, rect2.x + rect2.width);
        int y2 = Math.min(rect1.y + rect1.height, rect2.y + rect2.height);
        
        int intersectionWidth = Math.max(0, x2 - x1);
        int intersectionHeight = Math.max(0, y2 - y1);
        int intersectionArea = intersectionWidth * intersectionHeight;
        
        int area1 = rect1.width * rect1.height;
        int area2 = rect2.width * rect2.height;
        int unionArea = area1 + area2 - intersectionArea;
        
        return unionArea > 0 ? (double) intersectionArea / unionArea : 0.0;
    }
    
    /**
     * Calculate velocity change between two objects (for collision detection).
     */
    private double calculateVelocityChange(TrackedObject obj1, TrackedObject obj2) {
        Point vel1 = obj1.getVelocity();
        Point vel2 = obj2.getVelocity();
        
        // Calculate relative velocity magnitude
        double relativeVelocity = Math.sqrt(Math.pow(vel1.x - vel2.x, 2) + Math.pow(vel1.y - vel2.y, 2));
        
        return relativeVelocity;
    }
    
    /**
     * Find existing collision candidate or create new one.
     */
    private CollisionCandidate findOrCreateCandidate(TrackedObject obj1, TrackedObject obj2) {
        for (CollisionCandidate candidate : collisionCandidates) {
            if (candidate.matches(obj1, obj2)) {
                return candidate;
            }
        }
        
        CollisionCandidate newCandidate = new CollisionCandidate(obj1, obj2);
        collisionCandidates.add(newCandidate);
        return newCandidate;
    }
    
    /**
     * Create DetectedEvent from collision information.
     */
    private DetectedEvent createCollisionEvent(TrackedObject obj1, TrackedObject obj2, int frameNumber, double iou) {
        DetectedEvent event = new DetectedEvent();
        event.setStartFrame(Math.min(obj1.getFirstFrame(), obj2.getFirstFrame()));
        event.setEndFrame(frameNumber);
        event.setDetectionMethod("HEURISTIC");
        event.setConfidence(iou); // Use IOU as confidence metric
        
        // Add bounding boxes
        Rect box1 = obj1.getBoundingBox();
        Rect box2 = obj2.getBoundingBox();
        event.addBoundingBox(box1.x, box1.y, box1.width, box1.height, "Object1", iou);
        event.addBoundingBox(box2.x, box2.y, box2.width, box2.height, "Object2", iou);
        
        return event;
    }
    
    /**
     * Cleanup old frame history to prevent memory buildup.
     */
    private void cleanupHistory(int currentFrame, int keepFrames) {
        objectHistory.keySet().removeIf(frameNum -> frameNum < (currentFrame - keepFrames));
    }
    
    // Configuration setters (for tuning detection sensitivity)
    public void setMinContourArea(double area) { this.minContourArea = area; }
    public void setIouThreshold(double threshold) { this.iouThreshold = threshold; }
    public void setVelocityThreshold(double threshold) { this.velocityThreshold = threshold; }
    public void setConsecutiveFramesRequired(int frames) { this.consecutiveFramesRequired = frames; }
    public void setMaxDistanceTrack(double distance) { this.maxDistanceTrack = distance; }
    
    /**
     * TrackedObject class to maintain object state across frames.
     */
    private static class TrackedObject {
        private Rect boundingBox;
        private Point center;
        private Point velocity;
        private int firstFrame;
        private int lastFrame;
        private List<Point> trajectory;
        
        public TrackedObject(Rect boundingBox, int frameNumber) {
            this.boundingBox = boundingBox;
            this.center = new Point(boundingBox.x + boundingBox.width / 2.0, 
                                   boundingBox.y + boundingBox.height / 2.0);
            this.velocity = new Point(0, 0);
            this.firstFrame = frameNumber;
            this.lastFrame = frameNumber;
            this.trajectory = new ArrayList<>();
            trajectory.add(center);
        }
        
        public void update(Rect newBox, int frameNumber) {
            Point newCenter = new Point(newBox.x + newBox.width / 2.0, 
                                       newBox.y + newBox.height / 2.0);
            
            // Calculate velocity
            this.velocity = new Point(newCenter.x - center.x, newCenter.y - center.y);
            
            this.boundingBox = newBox;
            this.center = newCenter;
            this.lastFrame = frameNumber;
            this.trajectory.add(newCenter);
        }
        
        public Rect getBoundingBox() { return boundingBox; }
        public Point getCenter() { return center; }
        public Point getVelocity() { return velocity; }
        public int getFirstFrame() { return firstFrame; }
        public int getLastFrame() { return lastFrame; }
    }
    
    /**
     * CollisionCandidate tracks potential collisions across frames.
     */
    private static class CollisionCandidate {
        private int obj1Hash;
        private int obj2Hash;
        private int overlapCount;
        private int firstFrame;
        private int lastFrame;
        
        public CollisionCandidate(TrackedObject obj1, TrackedObject obj2) {
            this.obj1Hash = System.identityHashCode(obj1);
            this.obj2Hash = System.identityHashCode(obj2);
            this.overlapCount = 0;
            this.firstFrame = obj1.getFirstFrame();
        }
        
        public boolean matches(TrackedObject obj1, TrackedObject obj2) {
            int hash1 = System.identityHashCode(obj1);
            int hash2 = System.identityHashCode(obj2);
            return (hash1 == obj1Hash && hash2 == obj2Hash) || 
                   (hash1 == obj2Hash && hash2 == obj1Hash);
        }
        
        public void incrementOverlapCount(int frameNumber) {
            this.overlapCount++;
            this.lastFrame = frameNumber;
        }
        
        public int getOverlapCount() { return overlapCount; }
        public int getLastFrame() { return lastFrame; }
    }
    
    /**
     * Reset detector state (call when processing new video).
     */
    public void reset() {
        backgroundSubtractor = Video.createBackgroundSubtractorMOG2();
        objectHistory.clear();
        collisionCandidates.clear();
        currentFrameNumber = 0;
    }
}
