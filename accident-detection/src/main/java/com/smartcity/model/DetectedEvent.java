package com.smartcity.model;

import java.awt.Rectangle;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Represents a detected accident event from video processing.
 * Contains all relevant information for display and export.
 */
public class DetectedEvent {
    private String eventId;
    private int startFrame;
    private int endFrame;
    private LocalDateTime timestamp;
    private double confidence;
    private byte[] thumbnailImage;
    private String videoPath;
    private List<BoundingBox> boundingBoxes;
    private String detectionMethod;
    private String clipPath; // Path to exported video clip
    private boolean sentToReceiver;
    
    public DetectedEvent() {
        this.eventId = "EVT-" + System.currentTimeMillis();
        this.boundingBoxes = new ArrayList<>();
        this.timestamp = LocalDateTime.now();
        this.sentToReceiver = false;
    }
    
    /**
     * BoundingBox class to store detected object information
     */
    public static class BoundingBox {
        private int x, y, width, height;
        private String label;
        private double confidence;
        
        public BoundingBox(int x, int y, int width, int height, String label, double confidence) {
            this.x = x;
            this.y = y;
            this.width = width;
            this.height = height;
            this.label = label;
            this.confidence = confidence;
        }
        
        public Rectangle toRectangle() {
            return new Rectangle(x, y, width, height);
        }
        
        public int getX() { return x; }
        public int getY() { return y; }
        public int getWidth() { return width; }
        public int getHeight() { return height; }
        public String getLabel() { return label; }
        public double getConfidence() { return confidence; }
    }
    
    // Getters and Setters
    public String getEventId() { return eventId; }
    public void setEventId(String eventId) { this.eventId = eventId; }
    
    public int getStartFrame() { return startFrame; }
    public void setStartFrame(int startFrame) { this.startFrame = startFrame; }
    
    public int getEndFrame() { return endFrame; }
    public void setEndFrame(int endFrame) { this.endFrame = endFrame; }
    
    public LocalDateTime getTimestamp() { return timestamp; }
    public void setTimestamp(LocalDateTime timestamp) { this.timestamp = timestamp; }
    
    public double getConfidence() { return confidence; }
    public void setConfidence(double confidence) { this.confidence = confidence; }
    
    public byte[] getThumbnailImage() { return thumbnailImage; }
    public void setThumbnailImage(byte[] thumbnailImage) { this.thumbnailImage = thumbnailImage; }
    
    public String getVideoPath() { return videoPath; }
    public void setVideoPath(String videoPath) { this.videoPath = videoPath; }
    
    public List<BoundingBox> getBoundingBoxes() { return boundingBoxes; }
    public void setBoundingBoxes(List<BoundingBox> boundingBoxes) { this.boundingBoxes = boundingBoxes; }
    
    public String getDetectionMethod() { return detectionMethod; }
    public void setDetectionMethod(String detectionMethod) { this.detectionMethod = detectionMethod; }
    
    public String getClipPath() { return clipPath; }
    public void setClipPath(String clipPath) { this.clipPath = clipPath; }
    
    public boolean isSentToReceiver() { return sentToReceiver; }
    public void setSentToReceiver(boolean sentToReceiver) { this.sentToReceiver = sentToReceiver; }
    
    public void addBoundingBox(int x, int y, int width, int height, String label, double confidence) {
        boundingBoxes.add(new BoundingBox(x, y, width, height, label, confidence));
    }
}
