package com.smartcity.detection;

import org.opencv.core.*;
import org.opencv.dnn.Dnn;
import org.opencv.dnn.Net;
import org.opencv.imgproc.Imgproc;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Hand detector using ONNX model for detecting hands in images.
 * Supports both standalone hand detection models and multi-class models with hand class.
 */
public class HandDetector {
    private static final Logger logger = LoggerFactory.getLogger(HandDetector.class);
    
    private Net dnnNet;
    private boolean useGPU;
    private float confidenceThreshold;
    private float nmsThreshold;
    private int inputWidth;
    private int inputHeight;
    private boolean isLoaded;
    
    // Model type detection
    private boolean isYOLO;
    private int handClassId; // Class ID for "hand" in multi-class models
    
    public HandDetector() {
        this.confidenceThreshold = 0.35f;
        this.nmsThreshold = 0.4f;
        this.inputWidth = 640;
        this.inputHeight = 640;
        this.useGPU = false;
        this.isLoaded = false;
        this.handClassId = -1; // Will be determined from model
    }
    
    /**
     * Load hand detection model from ONNX file.
     * 
     * @param modelPath Path to ONNX model file
     * @param useGPU Whether to use GPU acceleration
     * @return true if model loaded successfully
     */
    public boolean loadModel(String modelPath, boolean useGPU) {
        try {
            File modelFile = new File(modelPath);
            if (!modelFile.exists()) {
                logger.warn("Hand model file not found: {}", modelPath);
                return false;
            }
            
            // Load ONNX model
            dnnNet = Dnn.readNetFromONNX(modelPath);
            
            if (dnnNet.empty()) {
                logger.error("Failed to load hand detection model");
                return false;
            }
            
            // Set backend
            this.useGPU = useGPU;
            if (useGPU) {
                try {
                    dnnNet.setPreferableBackend(Dnn.DNN_BACKEND_CUDA);
                    dnnNet.setPreferableTarget(Dnn.DNN_TARGET_CUDA);
                    logger.info("Hand detector using GPU acceleration");
                } catch (Exception e) {
                    logger.warn("GPU not available, falling back to CPU");
                    dnnNet.setPreferableBackend(Dnn.DNN_BACKEND_OPENCV);
                    dnnNet.setPreferableTarget(Dnn.DNN_TARGET_CPU);
                }
            } else {
                dnnNet.setPreferableBackend(Dnn.DNN_BACKEND_OPENCV);
                dnnNet.setPreferableTarget(Dnn.DNN_TARGET_CPU);
            }
            
            // Detect model type
            detectModelType(modelPath);
            
            isLoaded = true;
            logger.info("Hand detection model loaded successfully: {}", modelPath);
            return true;
            
        } catch (Exception e) {
            logger.error("Failed to load hand detection model", e);
            return false;
        }
    }
    
    private void detectModelType(String modelPath) {
        // Simple heuristic: if filename contains "yolo", it's YOLO
        String filename = new File(modelPath).getName().toLowerCase();
        isYOLO = filename.contains("yolo");
        
        // For multi-class models (like COCO), hand is typically class 0 or needs mapping
        // For dedicated hand models, assume single class (0)
        if (filename.contains("hand")) {
            handClassId = 0; // Dedicated hand model
        } else {
            // COCO: person=0, bicycle=1, car=2, ... (hand not in standard COCO)
            // Assume custom model or mediapipe-style where hand=0
            handClassId = 0;
        }
        
        logger.debug("Model type: {}, Hand class ID: {}", isYOLO ? "YOLO" : "Generic", handClassId);
    }
    
    /**
     * Detect hands in a frame.
     * 
     * @param frame Input frame (BGR)
     * @return List of detected hands with bounding boxes and confidence
     */
    public List<HandCollisionDetector.DetectedObject> detectHands(Mat frame) {
        List<HandCollisionDetector.DetectedObject> detections = new ArrayList<>();
        
        if (!isLoaded || dnnNet == null || dnnNet.empty()) {
            return detections;
        }
        
        try {
            // Prepare input blob
            Mat blob = Dnn.blobFromImage(frame, 1/255.0, 
                new Size(inputWidth, inputHeight), 
                new Scalar(0, 0, 0), true, false);
            
            dnnNet.setInput(blob);
            
            // Forward pass
            List<Mat> outputs = new ArrayList<>();
            dnnNet.forward(outputs, dnnNet.getUnconnectedOutLayersNames());
            
            // Parse detections based on model type
            if (isYOLO) {
                detections = parseYOLODetections(outputs, frame.width(), frame.height());
            } else {
                detections = parseGenericDetections(outputs, frame.width(), frame.height());
            }
            
            // Release outputs
            for (Mat output : outputs) {
                output.release();
            }
            blob.release();
            
        } catch (Exception e) {
            logger.error("Error during hand detection", e);
        }
        
        return detections;
    }
    
    private List<HandCollisionDetector.DetectedObject> parseYOLODetections(
            List<Mat> outputs, int frameWidth, int frameHeight) {
        
        List<HandCollisionDetector.DetectedObject> detections = new ArrayList<>();
        List<Rect> boxes = new ArrayList<>();
        List<Float> confidences = new ArrayList<>();
        
        for (Mat output : outputs) {
            for (int i = 0; i < output.rows(); i++) {
                Mat row = output.row(i);
                Mat scores = row.colRange(5, output.cols());
                Core.MinMaxLocResult mm = Core.minMaxLoc(scores);
                
                float confidence = (float) mm.maxVal;
                Point classIdPoint = mm.maxLoc;
                
                if (confidence >= confidenceThreshold) {
                    int classId = (int) classIdPoint.x;
                    
                    // Check if it's a hand class
                    if (classId == handClassId || isHandClass(classId)) {
                        float centerX = (float) row.get(0, 0)[0];
                        float centerY = (float) row.get(0, 1)[0];
                        float width = (float) row.get(0, 2)[0];
                        float height = (float) row.get(0, 3)[0];
                        
                        int left = (int) ((centerX - width / 2) * frameWidth);
                        int top = (int) ((centerY - height / 2) * frameHeight);
                        int boxWidth = (int) (width * frameWidth);
                        int boxHeight = (int) (height * frameHeight);
                        
                        boxes.add(new Rect(left, top, boxWidth, boxHeight));
                        confidences.add(confidence);
                    }
                }
            }
        }
        
        // Apply NMS
        MatOfRect2d boxesMat = new MatOfRect2d();
        List<Rect2d> boxes2d = new ArrayList<>();
        for (Rect r : boxes) {
            boxes2d.add(new Rect2d(r.x, r.y, r.width, r.height));
        }
        boxesMat.fromList(boxes2d);
        MatOfFloat confMat = new MatOfFloat();
        confMat.fromList(confidences);
        MatOfInt indices = new MatOfInt();
        
        Dnn.NMSBoxes(boxesMat, confMat, confidenceThreshold, nmsThreshold, indices);
        
        int[] indicesArray = indices.toArray();
        for (int idx : indicesArray) {
            detections.add(new HandCollisionDetector.DetectedObject(
                idx, "hand", confidences.get(idx), boxes.get(idx)
            ));
        }
        
        boxesMat.release();
        confMat.release();
        indices.release();
        
        return detections;
    }
    
    private List<HandCollisionDetector.DetectedObject> parseGenericDetections(
            List<Mat> outputs, int frameWidth, int frameHeight) {
        
        List<HandCollisionDetector.DetectedObject> detections = new ArrayList<>();
        
        if (outputs.isEmpty()) {
            return detections;
        }
        
        // Assume output format: [1, num_detections, 7] or reshaped
        // Where each detection is [image_id, label, confidence, x_min, y_min, x_max, y_max]
        Mat output = outputs.get(0);
        
        // Reshape if needed to [num_detections, 7]
        int numDetections = (int) output.total() / 7;
        Mat reshaped = output.reshape(1, numDetections);
        
        for (int i = 0; i < numDetections; i++) {
            // Extract detection data row
            double[] data = new double[7];
            reshaped.get(i, 0, data);
            
            float confidence = (float) data[2];
            
            if (confidence >= confidenceThreshold) {
                int classId = (int) data[1];
                
                if (classId == handClassId || isHandClass(classId)) {
                    float xMin = (float) data[3];
                    float yMin = (float) data[4];
                    float xMax = (float) data[5];
                    float yMax = (float) data[6];
                    
                    int left = (int) (xMin * frameWidth);
                    int top = (int) (yMin * frameHeight);
                    int right = (int) (xMax * frameWidth);
                    int bottom = (int) (yMax * frameHeight);
                    
                    Rect bbox = new Rect(left, top, right - left, bottom - top);
                    detections.add(new HandCollisionDetector.DetectedObject(
                        i, "hand", confidence, bbox
                    ));
                }
            }
        }
        
        return detections;
    }
    
    private boolean isHandClass(int classId) {
        // For multi-class models, check if this class ID represents hands
        // This is model-specific; for now, just check against configured ID
        return classId == handClassId;
    }
    
    public boolean isLoaded() {
        return isLoaded;
    }
    
    public void setConfidenceThreshold(float threshold) {
        this.confidenceThreshold = threshold;
    }
    
    public void setNmsThreshold(float threshold) {
        this.nmsThreshold = threshold;
    }
    
    public void setInputSize(int width, int height) {
        this.inputWidth = width;
        this.inputHeight = height;
    }
    
    public void setHandClassId(int classId) {
        this.handClassId = classId;
    }
    
    public void release() {
        if (dnnNet != null && !dnnNet.empty()) {
            // Note: OpenCV Java doesn't have explicit release for Net
            dnnNet = null;
        }
        isLoaded = false;
    }
}
