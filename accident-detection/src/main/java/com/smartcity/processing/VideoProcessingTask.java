package com.smartcity.processing;

import com.smartcity.detection.CollisionDetector;
import com.smartcity.detection.ModelObjectDetector;
import com.smartcity.model.DetectedEvent;
import org.opencv.core.*;
import org.opencv.imgcodecs.Imgcodecs;
import org.opencv.imgproc.Imgproc;
import org.opencv.videoio.VideoCapture;
import org.opencv.videoio.Videoio;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferByte;
import java.io.ByteArrayOutputStream;
import java.util.*;
import java.util.concurrent.*;

/**
 * VideoProcessingTask handles video analysis with accident detection.
 * Runs on a separate thread using ExecutorService.
 * Supports both heuristic and model-based detection modes.
 */
public class VideoProcessingTask implements Callable<List<DetectedEvent>> {
    private static final Logger logger = LoggerFactory.getLogger(VideoProcessingTask.class);
    
    private final String videoPath;
    private final String detectionMode; // "HEURISTIC", "MODEL_BASED", or "BOTH"
    private final int frameStep; // Process every Nth frame (default: 3)
    private final ProcessingCallback callback;
    
    private volatile boolean cancelled = false;
    private volatile boolean paused = false;
    
    private CollisionDetector heuristicDetector;
    private ModelObjectDetector modelDetector;
    
    /**
     * Callback interface for progress updates.
     */
    public interface ProcessingCallback {
        void onProgress(int currentFrame, int totalFrames, Mat currentFrameMat);
        void onEventDetected(DetectedEvent event, Mat frameMat);
        void onError(Exception e);
        void onComplete(List<DetectedEvent> allEvents);
    }
    
    /**
     * Builder for VideoProcessingTask configuration.
     */
    public static class Builder {
        private String videoPath;
        private String detectionMode = "HEURISTIC";
        private int frameStep = 3;
        private ProcessingCallback callback;
        
        // Heuristic detector config
        private double minContourArea = 500.0;
        private double iouThreshold = 0.3;
        private double velocityThreshold = 15.0;
        
        // Model detector config
        private String modelPath;
        private String configPath;
        private String classNamesPath;
        private boolean useGPU = false;
        private float confidenceThreshold = 0.5f;
        
        public Builder videoPath(String path) { this.videoPath = path; return this; }
        public Builder detectionMode(String mode) { this.detectionMode = mode; return this; }
        public Builder frameStep(int step) { this.frameStep = step; return this; }
        public Builder callback(ProcessingCallback callback) { this.callback = callback; return this; }
        
        public Builder minContourArea(double area) { this.minContourArea = area; return this; }
        public Builder iouThreshold(double threshold) { this.iouThreshold = threshold; return this; }
        public Builder velocityThreshold(double threshold) { this.velocityThreshold = threshold; return this; }
        
        public Builder modelPath(String path) { this.modelPath = path; return this; }
        public Builder configPath(String path) { this.configPath = path; return this; }
        public Builder classNamesPath(String path) { this.classNamesPath = path; return this; }
        public Builder useGPU(boolean use) { this.useGPU = use; return this; }
        public Builder confidenceThreshold(float threshold) { this.confidenceThreshold = threshold; return this; }
        
        public VideoProcessingTask build() {
            return new VideoProcessingTask(this);
        }
    }
    
    private VideoProcessingTask(Builder builder) {
        this.videoPath = builder.videoPath;
        this.detectionMode = builder.detectionMode;
        this.frameStep = builder.frameStep;
        this.callback = builder.callback;
        
        // Initialize detectors based on mode
        if ("HEURISTIC".equals(detectionMode) || "BOTH".equals(detectionMode)) {
            heuristicDetector = new CollisionDetector();
            heuristicDetector.setMinContourArea(builder.minContourArea);
            heuristicDetector.setIouThreshold(builder.iouThreshold);
            heuristicDetector.setVelocityThreshold(builder.velocityThreshold);
        }
        
        if ("MODEL_BASED".equals(detectionMode) || "BOTH".equals(detectionMode)) {
            if (builder.modelPath != null && !builder.modelPath.isEmpty()) {
                try {
                    modelDetector = new ModelObjectDetector(
                        builder.modelPath,
                        builder.configPath,
                        builder.classNamesPath,
                        builder.useGPU
                    );
                    modelDetector.setConfidenceThreshold(builder.confidenceThreshold);
                } catch (Exception e) {
                    logger.error("Failed to initialize model detector, falling back to heuristic", e);
                    // Fallback to heuristic if model fails
                    if (heuristicDetector == null) {
                        heuristicDetector = new CollisionDetector();
                    }
                }
            }
        }
    }
    
    @Override
    public List<DetectedEvent> call() throws Exception {
        logger.info("Starting video processing: {}", videoPath);
        List<DetectedEvent> allEvents = new ArrayList<>();
        
        VideoCapture capture = new VideoCapture(videoPath);
        if (!capture.isOpened()) {
            throw new RuntimeException("Failed to open video: " + videoPath);
        }
        
        int totalFrames = (int) capture.get(Videoio.CAP_PROP_FRAME_COUNT);
        double fps = capture.get(Videoio.CAP_PROP_FPS);
        
        logger.info("Video info: {} frames, {} fps", totalFrames, fps);
        
        Mat frame = new Mat();
        int frameNumber = 0;
        
        try {
            while (!cancelled) {
                // Handle pause
                while (paused && !cancelled) {
                    Thread.sleep(100);
                }
                
                if (!capture.read(frame) || frame.empty()) {
                    break; // End of video
                }
                
                frameNumber++;
                
                // Process every Nth frame
                if (frameNumber % frameStep == 0) {
                    List<DetectedEvent> frameEvents = processFrame(frame, frameNumber);
                    
                    for (DetectedEvent event : frameEvents) {
                        event.setVideoPath(videoPath);
                        event.setThumbnailImage(matToByteArray(frame));
                        allEvents.add(event);
                        
                        if (callback != null) {
                            callback.onEventDetected(event, frame.clone());
                        }
                    }
                }
                
                // Update progress
                if (callback != null && frameNumber % 30 == 0) {
                    callback.onProgress(frameNumber, totalFrames, frame.clone());
                }
            }
            
            logger.info("Video processing completed. Total events detected: {}", allEvents.size());
            
            if (callback != null && !cancelled) {
                callback.onComplete(allEvents);
            }
            
        } catch (Exception e) {
            logger.error("Error during video processing", e);
            if (callback != null) {
                callback.onError(e);
            }
            throw e;
        } finally {
            frame.release();
            capture.release();
        }
        
        return allEvents;
    }
    
    /**
     * Process a single frame with the configured detector(s).
     */
    private List<DetectedEvent> processFrame(Mat frame, int frameNumber) {
        List<DetectedEvent> events = new ArrayList<>();
        List<DetectedEvent> allDetections = new ArrayList<>();
        
        try {
            if (heuristicDetector != null) {
                List<DetectedEvent> heuristicEvents = heuristicDetector.processFrame(frame, frameNumber);
                allDetections.addAll(heuristicEvents);
                // Only add confirmed collisions to events
                for (DetectedEvent evt : heuristicEvents) {
                    if (evt.getBoundingBoxes().size() >= 2) {
                        events.add(evt);
                    }
                }
            }
            
            if (modelDetector != null) {
                List<DetectedEvent> modelEvents = modelDetector.processFrame(frame, frameNumber);
                allDetections.addAll(modelEvents);
                events.addAll(modelEvents);
            }
            
            // Draw all detections on frame
            drawDetectionsOnFrame(frame, allDetections, events);
            
        } catch (Exception e) {
            logger.error("Error processing frame {}", frameNumber, e);
        }
        
        return events;
    }
    
    /**
     * Draw bounding boxes on frame:
     * - Green for all detected objects
     * - Red for collision events
     */
    private void drawDetectionsOnFrame(Mat frame, List<DetectedEvent> allDetections, List<DetectedEvent> collisionEvents) {
        // First draw all objects in green
        for (DetectedEvent event : allDetections) {
            for (DetectedEvent.BoundingBox box : event.getBoundingBoxes()) {
                Rect rect = new Rect(box.getX(), box.getY(), box.getWidth(), box.getHeight());
                Imgproc.rectangle(frame, rect, new Scalar(0, 255, 0), 2); // Green
                
                String label = box.getLabel() + " " + String.format("%.2f", box.getConfidence());
                Imgproc.putText(frame, label,
                    new Point(rect.x, rect.y - 5),
                    Imgproc.FONT_HERSHEY_SIMPLEX, 0.5, new Scalar(0, 255, 0), 1);
            }
        }
        
        // Then draw collision events in red (will overlay green boxes)
        for (DetectedEvent event : collisionEvents) {
            if (event.getBoundingBoxes().size() >= 2) {
                for (DetectedEvent.BoundingBox box : event.getBoundingBoxes()) {
                    Rect rect = new Rect(box.getX(), box.getY(), box.getWidth(), box.getHeight());
                    Imgproc.rectangle(frame, rect, new Scalar(0, 0, 255), 3); // Red, thicker
                    
                    String label = "COLLISION: " + box.getLabel();
                    Imgproc.putText(frame, label,
                        new Point(rect.x, rect.y - 5),
                        Imgproc.FONT_HERSHEY_SIMPLEX, 0.6, new Scalar(0, 0, 255), 2);
                }
                
                // Draw "ACCIDENT DETECTED" banner
                String banner = "ACCIDENT DETECTED!";
                int[] baseLine = new int[1];
                Size textSize = Imgproc.getTextSize(banner, Imgproc.FONT_HERSHEY_SIMPLEX, 1.2, 2, baseLine);
                int x = (frame.width() - (int)textSize.width) / 2;
                int y = 50;
                
                // Draw background rectangle
                Imgproc.rectangle(frame,
                    new Point(x - 10, y - (int)textSize.height - 10),
                    new Point(x + (int)textSize.width + 10, y + 10),
                    new Scalar(0, 0, 255), -1); // Red filled
                
                // Draw text
                Imgproc.putText(frame, banner,
                    new Point(x, y),
                    Imgproc.FONT_HERSHEY_SIMPLEX, 1.2, new Scalar(255, 255, 255), 2);
            }
        }
    }
    
    /**
     * Convert OpenCV Mat to byte array (JPEG format).
     */
    private byte[] matToByteArray(Mat mat) {
        try {
            MatOfByte mob = new MatOfByte();
            Imgcodecs.imencode(".jpg", mat, mob);
            return mob.toArray();
        } catch (Exception e) {
            logger.error("Failed to convert Mat to byte array", e);
            return new byte[0];
        }
    }
    
    /**
     * Convert OpenCV Mat to BufferedImage.
     */
    public static BufferedImage matToBufferedImage(Mat mat) {
        int type = BufferedImage.TYPE_BYTE_GRAY;
        if (mat.channels() > 1) {
            type = BufferedImage.TYPE_3BYTE_BGR;
        }
        
        int bufferSize = mat.channels() * mat.cols() * mat.rows();
        byte[] buffer = new byte[bufferSize];
        mat.get(0, 0, buffer);
        
        BufferedImage image = new BufferedImage(mat.cols(), mat.rows(), type);
        final byte[] targetPixels = ((DataBufferByte) image.getRaster().getDataBuffer()).getData();
        System.arraycopy(buffer, 0, targetPixels, 0, buffer.length);
        
        return image;
    }
    
    public void cancel() {
        this.cancelled = true;
        logger.info("Video processing cancelled");
    }
    
    public void pause() {
        this.paused = true;
        logger.info("Video processing paused");
    }
    
    public void resume() {
        this.paused = false;
        logger.info("Video processing resumed");
    }
    
    public boolean isPaused() {
        return paused;
    }
    
    public boolean isCancelled() {
        return cancelled;
    }
}
