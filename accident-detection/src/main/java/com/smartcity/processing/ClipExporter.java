package com.smartcity.processing;

import com.smartcity.model.DetectedEvent;
import org.opencv.core.*;
import org.opencv.imgproc.Imgproc;
import org.opencv.videoio.VideoCapture;
import org.opencv.videoio.VideoWriter;
import org.opencv.videoio.Videoio;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * ClipExporter handles exporting video clips and images from detected events.
 * Supports exporting:
 * - Individual frames as images
 * - Short video clips (± n seconds around event)
 * - Annotated frames with bounding boxes
 */
public class ClipExporter {
    private static final Logger logger = LoggerFactory.getLogger(ClipExporter.class);
    
    private final String outputDirectory;
    private static final DateTimeFormatter DATE_FORMATTER = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss");
    
    public ClipExporter(String outputDirectory) {
        this.outputDirectory = outputDirectory;
        createOutputDirectory();
    }
    
    private void createOutputDirectory() {
        try {
            Path path = Paths.get(outputDirectory);
            if (!Files.exists(path)) {
                Files.createDirectories(path);
                logger.info("Created output directory: {}", outputDirectory);
            }
        } catch (Exception e) {
            logger.error("Failed to create output directory: {}", outputDirectory, e);
        }
    }
    
    /**
     * Export a single frame as an image file.
     * 
     * @param event The detected event
     * @param videoPath Path to source video
     * @param annotate Whether to draw bounding boxes on the image
     * @return Path to exported image file, or null if export failed
     */
    public String exportFrameImage(DetectedEvent event, String videoPath, boolean annotate) {
        VideoCapture capture = new VideoCapture(videoPath);
        if (!capture.isOpened()) {
            logger.error("Failed to open video for frame export: {}", videoPath);
            return null;
        }
        
        try {
            // Seek to the frame with maximum activity (middle of event)
            int targetFrame = (event.getStartFrame() + event.getEndFrame()) / 2;
            capture.set(Videoio.CAP_PROP_POS_FRAMES, targetFrame);
            
            Mat frame = new Mat();
            if (!capture.read(frame) || frame.empty()) {
                logger.error("Failed to read frame {}", targetFrame);
                return null;
            }
            
            // Annotate if requested
            if (annotate && !event.getBoundingBoxes().isEmpty()) {
                annotateFrame(frame, event);
            }
            
            // Generate filename
            String timestamp = event.getTimestamp().format(DATE_FORMATTER);
            String filename = String.format("event_%s_frame%d.jpg", timestamp, targetFrame);
            String filePath = Paths.get(outputDirectory, filename).toString();
            
            // Save image
            org.opencv.imgcodecs.Imgcodecs.imwrite(filePath, frame);
            
            logger.info("Exported frame image: {}", filePath);
            frame.release();
            
            return filePath;
            
        } finally {
            capture.release();
        }
    }
    
    /**
     * Export a video clip around the detected event.
     * 
     * @param event The detected event
     * @param videoPath Path to source video
     * @param secondsBefore Seconds to include before event start
     * @param secondsAfter Seconds to include after event end
     * @param annotate Whether to draw bounding boxes on frames
     * @return Path to exported video clip, or null if export failed
     */
    public String exportVideoClip(DetectedEvent event, String videoPath, 
                                  int secondsBefore, int secondsAfter, boolean annotate) {
        VideoCapture capture = new VideoCapture(videoPath);
        if (!capture.isOpened()) {
            logger.error("Failed to open video for clip export: {}", videoPath);
            return null;
        }
        
        try {
            double fps = capture.get(Videoio.CAP_PROP_FPS);
            int frameWidth = (int) capture.get(Videoio.CAP_PROP_FRAME_WIDTH);
            int frameHeight = (int) capture.get(Videoio.CAP_PROP_FRAME_HEIGHT);
            
            // Calculate frame range
            int startFrame = Math.max(0, event.getStartFrame() - (int)(secondsBefore * fps));
            int endFrame = event.getEndFrame() + (int)(secondsAfter * fps);
            int totalFrames = (int) capture.get(Videoio.CAP_PROP_FRAME_COUNT);
            endFrame = Math.min(endFrame, totalFrames - 1);
            
            // Generate output filename
            String timestamp = event.getTimestamp().format(DATE_FORMATTER);
            String filename = String.format("clip_%s_frames%d-%d.mp4", timestamp, startFrame, endFrame);
            String filePath = Paths.get(outputDirectory, filename).toString();
            
            // Initialize video writer
            int fourcc = VideoWriter.fourcc('m', 'p', '4', 'v'); // MP4 codec
            VideoWriter writer = new VideoWriter(filePath, fourcc, fps, 
                                                new Size(frameWidth, frameHeight), true);
            
            if (!writer.isOpened()) {
                logger.error("Failed to initialize video writer for: {}", filePath);
                return null;
            }
            
            // Seek to start frame
            capture.set(Videoio.CAP_PROP_POS_FRAMES, startFrame);
            
            Mat frame = new Mat();
            int currentFrame = startFrame;
            
            while (currentFrame <= endFrame) {
                if (!capture.read(frame) || frame.empty()) {
                    break;
                }
                
                // Annotate if requested and within event range
                if (annotate && currentFrame >= event.getStartFrame() && 
                    currentFrame <= event.getEndFrame()) {
                    annotateFrame(frame, event);
                    
                    // Add frame counter and event info
                    String text = String.format("Frame: %d | Event: %s", currentFrame, event.getEventId());
                    Imgproc.putText(frame, text, new Point(10, 30), 
                                   Imgproc.FONT_HERSHEY_SIMPLEX, 0.7, new Scalar(0, 255, 0), 2);
                }
                
                writer.write(frame);
                currentFrame++;
            }
            
            logger.info("Exported video clip: {} ({} frames)", filePath, currentFrame - startFrame);
            
            frame.release();
            writer.release();
            
            return filePath;
            
        } finally {
            capture.release();
        }
    }
    
    /**
     * Annotate frame with bounding boxes and labels.
     */
    private void annotateFrame(Mat frame, DetectedEvent event) {
        for (DetectedEvent.BoundingBox bbox : event.getBoundingBoxes()) {
            // Draw rectangle
            Rect rect = new Rect(bbox.getX(), bbox.getY(), bbox.getWidth(), bbox.getHeight());
            Scalar color = new Scalar(0, 0, 255); // Red for collision objects
            Imgproc.rectangle(frame, rect.tl(), rect.br(), color, 2);
            
            // Draw label
            String label = String.format("%s (%.2f)", bbox.getLabel(), bbox.getConfidence());
            int baseline[] = {0};
            Size textSize = Imgproc.getTextSize(label, Imgproc.FONT_HERSHEY_SIMPLEX, 0.5, 1, baseline);
            
            Point labelPos = new Point(bbox.getX(), bbox.getY() - 5);
            Imgproc.rectangle(frame, 
                            new Point(labelPos.x, labelPos.y - textSize.height - 5),
                            new Point(labelPos.x + textSize.width, labelPos.y + baseline[0]),
                            color, -1);
            
            Imgproc.putText(frame, label, labelPos, 
                          Imgproc.FONT_HERSHEY_SIMPLEX, 0.5, new Scalar(255, 255, 255), 1);
        }
        
        // Add event info overlay
        String eventInfo = String.format("Event: %s | Confidence: %.2f | Method: %s", 
                                        event.getEventId(), 
                                        event.getConfidence(), 
                                        event.getDetectionMethod());
        Imgproc.putText(frame, eventInfo, new Point(10, frame.rows() - 10), 
                       Imgproc.FONT_HERSHEY_SIMPLEX, 0.6, new Scalar(0, 255, 255), 2);
    }
    
    /**
     * Export event metadata as JSON file.
     */
    public String exportEventMetadata(DetectedEvent event) {
        try {
            String timestamp = event.getTimestamp().format(DATE_FORMATTER);
            String filename = String.format("event_%s_metadata.json", timestamp);
            String filePath = Paths.get(outputDirectory, filename).toString();
            
            // Build JSON manually (or use Jackson/Gson if available)
            StringBuilder json = new StringBuilder();
            json.append("{\n");
            json.append(String.format("  \"eventId\": \"%s\",\n", event.getEventId()));
            json.append(String.format("  \"timestamp\": \"%s\",\n", event.getTimestamp()));
            json.append(String.format("  \"startFrame\": %d,\n", event.getStartFrame()));
            json.append(String.format("  \"endFrame\": %d,\n", event.getEndFrame()));
            json.append(String.format("  \"confidence\": %.4f,\n", event.getConfidence()));
            json.append(String.format("  \"detectionMethod\": \"%s\",\n", event.getDetectionMethod()));
            json.append(String.format("  \"videoPath\": \"%s\",\n", event.getVideoPath()));
            json.append("  \"boundingBoxes\": [\n");
            
            for (int i = 0; i < event.getBoundingBoxes().size(); i++) {
                DetectedEvent.BoundingBox bbox = event.getBoundingBoxes().get(i);
                json.append("    {\n");
                json.append(String.format("      \"label\": \"%s\",\n", bbox.getLabel()));
                json.append(String.format("      \"confidence\": %.4f,\n", bbox.getConfidence()));
                json.append(String.format("      \"x\": %d,\n", bbox.getX()));
                json.append(String.format("      \"y\": %d,\n", bbox.getY()));
                json.append(String.format("      \"width\": %d,\n", bbox.getWidth()));
                json.append(String.format("      \"height\": %d\n", bbox.getHeight()));
                json.append(i < event.getBoundingBoxes().size() - 1 ? "    },\n" : "    }\n");
            }
            
            json.append("  ]\n");
            json.append("}\n");
            
            Files.write(Paths.get(filePath), json.toString().getBytes());
            logger.info("Exported event metadata: {}", filePath);
            
            return filePath;
            
        } catch (Exception e) {
            logger.error("Failed to export event metadata", e);
            return null;
        }
    }
    
    public String getOutputDirectory() {
        return outputDirectory;
    }
}
