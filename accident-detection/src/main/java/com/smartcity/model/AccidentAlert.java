package com.smartcity.model;

import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.Arrays;

/**
 * AccidentAlert model class representing a detected accident event.
 * This class is serializable for TCP transmission to the ReceiverApp.
 */
public class AccidentAlert implements Serializable {
    private static final long serialVersionUID = 1L;
    
    private String alertId;
    private LocalDateTime timestamp;
    private byte[] imageData;
    private double latitude;
    private double longitude;
    private String location;
    private double confidence;
    private String detectionMethod; // "HEURISTIC" or "MODEL_BASED"
    private String description;
    
    // For video analysis
    private int frameNumber;
    private int startFrame;
    private int endFrame;
    private String videoSource;
    
    public AccidentAlert() {
        this.alertId = generateAlertId();
        this.timestamp = LocalDateTime.now();
    }
    
    public AccidentAlert(byte[] imageData, double latitude, double longitude) {
        this();
        this.imageData = imageData;
        this.latitude = latitude;
        this.longitude = longitude;
    }
    
    private String generateAlertId() {
        return "ALERT-" + System.currentTimeMillis() + "-" + (int)(Math.random() * 1000);
    }
    
    // Getters and Setters
    public String getAlertId() { return alertId; }
    public void setAlertId(String alertId) { this.alertId = alertId; }
    
    public LocalDateTime getTimestamp() { return timestamp; }
    public void setTimestamp(LocalDateTime timestamp) { this.timestamp = timestamp; }
    
    public byte[] getImageData() { return imageData; }
    public void setImageData(byte[] imageData) { this.imageData = imageData; }
    
    public double getLatitude() { return latitude; }
    public void setLatitude(double latitude) { this.latitude = latitude; }
    
    public double getLongitude() { return longitude; }
    public void setLongitude(double longitude) { this.longitude = longitude; }
    
    public String getLocation() { return location; }
    public void setLocation(String location) { this.location = location; }
    
    public double getConfidence() { return confidence; }
    public void setConfidence(double confidence) { this.confidence = confidence; }
    
    public String getDetectionMethod() { return detectionMethod; }
    public void setDetectionMethod(String detectionMethod) { this.detectionMethod = detectionMethod; }
    
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    
    public int getFrameNumber() { return frameNumber; }
    public void setFrameNumber(int frameNumber) { this.frameNumber = frameNumber; }
    
    public int getStartFrame() { return startFrame; }
    public void setStartFrame(int startFrame) { this.startFrame = startFrame; }
    
    public int getEndFrame() { return endFrame; }
    public void setEndFrame(int endFrame) { this.endFrame = endFrame; }
    
    public String getVideoSource() { return videoSource; }
    public void setVideoSource(String videoSource) { this.videoSource = videoSource; }
    
    @Override
    public String toString() {
        return String.format("AccidentAlert[id=%s, time=%s, confidence=%.2f, method=%s, location=(%.4f,%.4f)]",
                alertId, timestamp, confidence, detectionMethod, latitude, longitude);
    }
}
