package com.smartcity.detection;

import com.smartcity.model.DetectedEvent;
import org.opencv.core.*;
import org.opencv.dnn.Dnn;
import org.opencv.dnn.Net;
import org.opencv.imgproc.Imgproc;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;

/**
 * Model-based object detection using OpenCV DNN module with YOLOv5/YOLOv8 or SSD.
 * Supports ONNX and Darknet model formats.
 * 
 * Configurable thresholds:
 * - CONFIDENCE_THRESHOLD: Minimum confidence for object detection (0.0-1.0)
 * - NMS_THRESHOLD: Non-maximum suppression threshold (0.0-1.0)
 * - IOU_COLLISION_THRESHOLD: IOU for collision detection between objects
 * - VELOCITY_COLLISION_THRESHOLD: Relative velocity threshold for collision
 * - CONSECUTIVE_FRAMES_COLLISION: Frames with overlap needed to confirm collision
 */
public class ModelObjectDetector {
    private static final Logger logger = LoggerFactory.getLogger(ModelObjectDetector.class);
    
    // Configurable thresholds
    private float confidenceThreshold = 0.5f;          // Min confidence for detections
    private float nmsThreshold = 0.4f;                 // NMS threshold to remove duplicates
    private double iouCollisionThreshold = 0.3;        // IOU for collision detection
    private double velocityCollisionThreshold = 20.0;  // Min velocity change for collision
    private int consecutiveFramesCollision = 3;        // Frames needed to confirm collision
    
    private Net dnnNet;
    private List<String> classNames;
    private boolean useGPU;
    private int inputWidth = 640;  // YOLO default
    private int inputHeight = 640;
    
    private Map<Integer, List<DetectedObject>> objectHistory;
    private List<CollisionCandidate> collisionCandidates;
    
    /**
     * Initialize the model-based detector.
     * 
     * @param modelPath Path to ONNX or Darknet model file
     * @param configPath Path to config file (null for ONNX)
     * @param classNamesPath Path to file with class names (one per line)
     * @param useGPU Whether to use GPU acceleration (requires CUDA build)
     */
    public ModelObjectDetector(String modelPath, String configPath, String classNamesPath, boolean useGPU) {
        this.useGPU = useGPU;
        this.objectHistory = new HashMap<>();
        this.collisionCandidates = new ArrayList<>();
        
        loadModel(modelPath, configPath);
        loadClassNames(classNamesPath);
    }
    
    private void loadModel(String modelPath, String configPath) {
        try {
            if (configPath != null && !configPath.isEmpty()) {
                // Darknet model
                dnnNet = Dnn.readNetFromDarknet(configPath, modelPath);
            } else {
                // ONNX model
                dnnNet = Dnn.readNetFromONNX(modelPath);
            }
            
            if (useGPU) {
                dnnNet.setPreferableBackend(Dnn.DNN_BACKEND_CUDA);
                dnnNet.setPreferableTarget(Dnn.DNN_TARGET_CUDA);
                logger.info("GPU acceleration enabled for DNN");
            } else {
                dnnNet.setPreferableBackend(Dnn.DNN_BACKEND_OPENCV);
                dnnNet.setPreferableTarget(Dnn.DNN_TARGET_CPU);
                logger.info("Using CPU for DNN inference");
            }
            
            logger.info("Model loaded successfully: {}", modelPath);
        } catch (Exception e) {
            logger.error("Failed to load model: {}", modelPath, e);
            throw new RuntimeException("Model loading failed", e);
        }
    }
    
    private void loadClassNames(String classNamesPath) {
        this.classNames = new ArrayList<>();
        if (classNamesPath == null || classNamesPath.isEmpty()) {
            // Default COCO classes (80 classes)
            classNames.addAll(Arrays.asList("person", "bicycle", "car", "motorcycle", "airplane", 
                "bus", "train", "truck", "boat", "traffic light", "fire hydrant", "stop sign",
                "parking meter", "bench", "bird", "cat", "dog", "horse", "sheep", "cow"));
            // Add more as needed...
        } else {
            try {
                java.io.BufferedReader reader = new java.io.BufferedReader(
                    new java.io.FileReader(classNamesPath));
                String line;
                while ((line = reader.readLine()) != null) {
                    classNames.add(line.trim());
                }
                reader.close();
                logger.info("Loaded {} class names from {}", classNames.size(), classNamesPath);
            } catch (Exception e) {
                logger.error("Failed to load class names from {}", classNamesPath, e);
            }
        }
    }
    
    /**
     * Process a frame with object detection and collision detection.
     * 
     * @param frame Input frame (BGR Mat)
     * @param frameNumber Frame index in video
     * @return List of detected collision events
     */
    public List<DetectedEvent> processFrame(Mat frame, int frameNumber) {
        List<DetectedEvent> detectedEvents = new ArrayList<>();
        
        // Prepare input blob
        Mat blob = Dnn.blobFromImage(frame, 1/255.0, new Size(inputWidth, inputHeight), 
                                     new Scalar(0), true, false);
        dnnNet.setInput(blob);
        
        // Forward pass
        List<Mat> results = new ArrayList<>();
        List<String> outBlobNames = getOutputNames();
        dnnNet.forward(results, outBlobNames);
        
        // Parse detections
        List<DetectedObject> detections = parseDetections(results, frame.cols(), frame.rows());
        
        // Apply Non-Maximum Suppression
        detections = applyNMS(detections);
        
        // Track objects
        List<DetectedObject> trackedObjects = trackObjects(detections, frameNumber);
        objectHistory.put(frameNumber, trackedObjects);
        
        // Detect collisions
        detectedEvents.addAll(detectCollisions(trackedObjects, frameNumber));
        
        // Cleanup old history
        cleanupHistory(frameNumber, 30);
        
        // Release
        blob.release();
        for (Mat mat : results) {
            mat.release();
        }
        
        return detectedEvents;
    }
    
    /**
     * Get output layer names from the network.
     */
    private List<String> getOutputNames() {
        List<String> names = new ArrayList<>();
        List<Integer> outLayers = dnnNet.getUnconnectedOutLayers().toList();
        List<String> layersNames = dnnNet.getLayerNames();
        
        for (Integer layerIndex : outLayers) {
            names.add(layersNames.get(layerIndex - 1));
        }
        return names;
    }
    
    /**
     * Parse detection results from network output.
     */
    private List<DetectedObject> parseDetections(List<Mat> outputs, int frameWidth, int frameHeight) {
        List<DetectedObject> detections = new ArrayList<>();
        
        for (Mat output : outputs) {
            for (int i = 0; i < output.rows(); i++) {
                Mat row = output.row(i);
                Mat scores = row.colRange(5, output.cols());
                Core.MinMaxLocResult mm = Core.minMaxLoc(scores);
                float confidence = (float) mm.maxVal;
                Point classIdPoint = mm.maxLoc;
                
                if (confidence > confidenceThreshold) {
                    int centerX = (int) (row.get(0, 0)[0] * frameWidth);
                    int centerY = (int) (row.get(0, 1)[0] * frameHeight);
                    int width = (int) (row.get(0, 2)[0] * frameWidth);
                    int height = (int) (row.get(0, 3)[0] * frameHeight);
                    int left = centerX - width / 2;
                    int top = centerY - height / 2;
                    
                    int classId = (int) classIdPoint.x;
                    String className = classId < classNames.size() ? classNames.get(classId) : "Unknown";
                    
                    Rect bbox = new Rect(left, top, width, height);
                    detections.add(new DetectedObject(bbox, className, confidence, classId));
                }
            }
        }
        
        return detections;
    }
    
    /**
     * Apply Non-Maximum Suppression to remove duplicate detections.
     */
    private List<DetectedObject> applyNMS(List<DetectedObject> detections) {
        if (detections.isEmpty()) {
            return detections;
        }
        
        List<Rect2d> boxes = new ArrayList<>();
        List<Float> confidences = new ArrayList<>();
        
        for (DetectedObject obj : detections) {
            boxes.add(new Rect2d(obj.bbox.x, obj.bbox.y, obj.bbox.width, obj.bbox.height));
            confidences.add(obj.confidence);
        }
        
        MatOfRect2d boxesMat = new MatOfRect2d();
        boxesMat.fromList(boxes);
        
        MatOfFloat confidencesMat = new MatOfFloat();
        confidencesMat.fromList(confidences);
        
        MatOfInt indices = new MatOfInt();
        Dnn.NMSBoxes(boxesMat, confidencesMat, confidenceThreshold, nmsThreshold, indices);
        
        List<DetectedObject> nmsDetections = new ArrayList<>();
        int[] indicesArray = indices.toArray();
        for (int idx : indicesArray) {
            nmsDetections.add(detections.get(idx));
        }
        
        return nmsDetections;
    }
    
    /**
     * Track objects across frames.
     */
    private List<DetectedObject> trackObjects(List<DetectedObject> detections, int frameNumber) {
        List<DetectedObject> previousObjects = objectHistory.getOrDefault(frameNumber - 1, new ArrayList<>());
        
        for (DetectedObject detection : detections) {
            DetectedObject matched = matchToPreviousObject(detection, previousObjects);
            if (matched != null) {
                detection.trackingId = matched.trackingId;
                detection.updateVelocity(matched);
            } else {
                detection.trackingId = UUID.randomUUID().toString();
            }
            detection.frameNumber = frameNumber;
        }
        
        return detections;
    }
    
    /**
     * Match current detection to previous frame's object.
     */
    private DetectedObject matchToPreviousObject(DetectedObject current, List<DetectedObject> previousObjects) {
        Point currentCenter = current.getCenter();
        DetectedObject bestMatch = null;
        double minDistance = 100.0; // Max tracking distance
        
        for (DetectedObject prev : previousObjects) {
            // Match by class and proximity
            if (prev.className.equals(current.className)) {
                Point prevCenter = prev.getCenter();
                double distance = Math.sqrt(Math.pow(currentCenter.x - prevCenter.x, 2) + 
                                          Math.pow(currentCenter.y - prevCenter.y, 2));
                
                if (distance < minDistance) {
                    minDistance = distance;
                    bestMatch = prev;
                }
            }
        }
        
        return bestMatch;
    }
    
    /**
     * Detect collisions based on object overlap and velocity.
     */
    private List<DetectedEvent> detectCollisions(List<DetectedObject> objects, int frameNumber) {
        List<DetectedEvent> events = new ArrayList<>();
        
        // Check all pairs for collision
        for (int i = 0; i < objects.size(); i++) {
            for (int j = i + 1; j < objects.size(); j++) {
                DetectedObject obj1 = objects.get(i);
                DetectedObject obj2 = objects.get(j);
                
                double iou = calculateIOU(obj1.bbox, obj2.bbox);
                
                if (iou > iouCollisionThreshold) {
                    double relativeVelocity = calculateRelativeVelocity(obj1, obj2);
                    
                    if (relativeVelocity > velocityCollisionThreshold) {
                        CollisionCandidate candidate = findOrCreateCandidate(obj1, obj2);
                        candidate.incrementOverlapCount(frameNumber);
                        
                        if (candidate.getOverlapCount() >= consecutiveFramesCollision) {
                            DetectedEvent event = createCollisionEvent(obj1, obj2, frameNumber, iou);
                            events.add(event);
                            logger.info("Model-based collision detected at frame {}: {} <-> {}, IOU={}, velocity={}", 
                                      frameNumber, obj1.className, obj2.className, iou, relativeVelocity);
                            collisionCandidates.remove(candidate);
                        }
                    }
                }
            }
        }
        
        // Cleanup old candidates
        collisionCandidates.removeIf(c -> (frameNumber - c.getLastFrame()) > consecutiveFramesCollision * 2);
        
        return events;
    }
    
    private double calculateIOU(Rect rect1, Rect rect2) {
        int x1 = Math.max(rect1.x, rect2.x);
        int y1 = Math.max(rect1.y, rect2.y);
        int x2 = Math.min(rect1.x + rect1.width, rect2.x + rect2.width);
        int y2 = Math.min(rect1.y + rect1.height, rect2.y + rect2.height);
        
        double intersectionArea = Math.max(0, x2 - x1) * Math.max(0, y2 - y1);
        double unionArea = rect1.area() + rect2.area() - intersectionArea;
        
        return unionArea > 0 ? intersectionArea / unionArea : 0.0;
    }
    
    private double calculateRelativeVelocity(DetectedObject obj1, DetectedObject obj2) {
        return Math.sqrt(Math.pow(obj1.velocityX - obj2.velocityX, 2) + 
                        Math.pow(obj1.velocityY - obj2.velocityY, 2));
    }
    
    private CollisionCandidate findOrCreateCandidate(DetectedObject obj1, DetectedObject obj2) {
        for (CollisionCandidate candidate : collisionCandidates) {
            if (candidate.matches(obj1.trackingId, obj2.trackingId)) {
                return candidate;
            }
        }
        
        CollisionCandidate newCandidate = new CollisionCandidate(obj1.trackingId, obj2.trackingId);
        collisionCandidates.add(newCandidate);
        return newCandidate;
    }
    
    private DetectedEvent createCollisionEvent(DetectedObject obj1, DetectedObject obj2, int frameNumber, double iou) {
        DetectedEvent event = new DetectedEvent();
        event.setStartFrame(Math.min(obj1.frameNumber, obj2.frameNumber));
        event.setEndFrame(frameNumber);
        event.setDetectionMethod("MODEL_BASED");
        event.setConfidence(Math.min(obj1.confidence, obj2.confidence));
        
        event.addBoundingBox(obj1.bbox.x, obj1.bbox.y, obj1.bbox.width, obj1.bbox.height, 
                           obj1.className, obj1.confidence);
        event.addBoundingBox(obj2.bbox.x, obj2.bbox.y, obj2.bbox.width, obj2.bbox.height, 
                           obj2.className, obj2.confidence);
        
        return event;
    }
    
    private void cleanupHistory(int currentFrame, int keepFrames) {
        objectHistory.keySet().removeIf(frameNum -> frameNum < (currentFrame - keepFrames));
    }
    
    // Configuration setters
    public void setConfidenceThreshold(float threshold) { this.confidenceThreshold = threshold; }
    public void setNmsThreshold(float threshold) { this.nmsThreshold = threshold; }
    public void setIouCollisionThreshold(double threshold) { this.iouCollisionThreshold = threshold; }
    public void setVelocityCollisionThreshold(double threshold) { this.velocityCollisionThreshold = threshold; }
    public void setConsecutiveFramesCollision(int frames) { this.consecutiveFramesCollision = frames; }
    public void setInputSize(int width, int height) { 
        this.inputWidth = width; 
        this.inputHeight = height; 
    }
    
    /**
     * DetectedObject class to represent a detected object.
     */
    private static class DetectedObject {
        Rect bbox;
        String className;
        float confidence;
        int classId;
        String trackingId;
        int frameNumber;
        double velocityX = 0.0;
        double velocityY = 0.0;
        
        public DetectedObject(Rect bbox, String className, float confidence, int classId) {
            this.bbox = bbox;
            this.className = className;
            this.confidence = confidence;
            this.classId = classId;
        }
        
        public Point getCenter() {
            return new Point(bbox.x + bbox.width / 2.0, bbox.y + bbox.height / 2.0);
        }
        
        public void updateVelocity(DetectedObject previous) {
            Point currentCenter = getCenter();
            Point prevCenter = previous.getCenter();
            this.velocityX = currentCenter.x - prevCenter.x;
            this.velocityY = currentCenter.y - prevCenter.y;
        }
    }
    
    /**
     * CollisionCandidate for tracking potential collisions.
     */
    private static class CollisionCandidate {
        private String obj1Id;
        private String obj2Id;
        private int overlapCount;
        private int lastFrame;
        
        public CollisionCandidate(String obj1Id, String obj2Id) {
            this.obj1Id = obj1Id;
            this.obj2Id = obj2Id;
            this.overlapCount = 0;
        }
        
        public boolean matches(String id1, String id2) {
            return (id1.equals(obj1Id) && id2.equals(obj2Id)) || 
                   (id1.equals(obj2Id) && id2.equals(obj1Id));
        }
        
        public void incrementOverlapCount(int frameNumber) {
            this.overlapCount++;
            this.lastFrame = frameNumber;
        }
        
        public int getOverlapCount() { return overlapCount; }
        public int getLastFrame() { return lastFrame; }
    }
    
    public void reset() {
        objectHistory.clear();
        collisionCandidates.clear();
    }
}
