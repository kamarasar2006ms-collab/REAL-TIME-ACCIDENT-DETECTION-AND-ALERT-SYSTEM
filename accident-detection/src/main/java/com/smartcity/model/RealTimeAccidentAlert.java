package com.smartcity.model;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Real-time accident alert model for camera-based detection.
 * Designed for JSON serialization and TCP transmission.
 */
public class RealTimeAccidentAlert {
    private String alertId;
    private String eventType; // "collision", "hand_collision", etc.
    private long timestamp;
    private int cameraId;
    private int frameIndex;
    private long eventStartTimestamp;
    private long eventEndTimestamp;
    private Location location;
    private String topImageBase64;
    private List<DetectedObject> objects;
    private Metadata meta;
    
    public RealTimeAccidentAlert() {
        this.alertId = UUID.randomUUID().toString();
        this.eventType = "collision"; // Default type
        this.timestamp = System.currentTimeMillis();
        this.location = new Location();
        this.objects = new ArrayList<>();
        this.meta = new Metadata();
    }
    
    // Getters and Setters
    public String getAlertId() { return alertId; }
    public void setAlertId(String alertId) { this.alertId = alertId; }
    
    public String getEventType() { return eventType; }
    public void setEventType(String eventType) { this.eventType = eventType; }
    
    public long getTimestamp() { return timestamp; }
    public void setTimestamp(long timestamp) { this.timestamp = timestamp; }
    
    public int getCameraId() { return cameraId; }
    public void setCameraId(int cameraId) { this.cameraId = cameraId; }
    
    public int getFrameIndex() { return frameIndex; }
    public void setFrameIndex(int frameIndex) { this.frameIndex = frameIndex; }
    
    public long getEventStartTimestamp() { return eventStartTimestamp; }
    public void setEventStartTimestamp(long eventStartTimestamp) { 
        this.eventStartTimestamp = eventStartTimestamp; 
    }
    
    public long getEventEndTimestamp() { return eventEndTimestamp; }
    public void setEventEndTimestamp(long eventEndTimestamp) { 
        this.eventEndTimestamp = eventEndTimestamp; 
    }
    
    public Location getLocation() { return location; }
    public void setLocation(Location location) { this.location = location; }
    
    public String getTopImageBase64() { return topImageBase64; }
    public void setTopImageBase64(String topImageBase64) { 
        this.topImageBase64 = topImageBase64; 
    }
    
    public List<DetectedObject> getObjects() { return objects; }
    public void setObjects(List<DetectedObject> objects) { this.objects = objects; }
    
    public Metadata getMeta() { return meta; }
    public void setMeta(Metadata meta) { this.meta = meta; }
    
    // Inner classes
    public static class Location {
        private Double lat;
        private Double lon;
        
        public Location() {
            this.lat = null;
            this.lon = null;
        }
        
        public Location(Double lat, Double lon) {
            this.lat = lat;
            this.lon = lon;
        }
        
        public Double getLat() { return lat; }
        public void setLat(Double lat) { this.lat = lat; }
        
        public Double getLon() { return lon; }
        public void setLon(Double lon) { this.lon = lon; }
    }
    
    public static class DetectedObject {
        private int id;
        private String label;
        private double confidence;
        private int[] bbox; // [x, y, w, h]
        
        public DetectedObject() {
            this.bbox = new int[4];
        }
        
        public DetectedObject(int id, String label, double confidence, int x, int y, int w, int h) {
            this.id = id;
            this.label = label;
            this.confidence = confidence;
            this.bbox = new int[]{x, y, w, h};
        }
        
        public int getId() { return id; }
        public void setId(int id) { this.id = id; }
        
        public String getLabel() { return label; }
        public void setLabel(String label) { this.label = label; }
        
        public double getConfidence() { return confidence; }
        public void setConfidence(double confidence) { this.confidence = confidence; }
        
        public int[] getBbox() { return bbox; }
        public void setBbox(int[] bbox) { this.bbox = bbox; }
    }
    
    public static class Metadata {
        private double iou;
        private double relativeVelocity;
        private String detectionMode;
        private String objectType; // "vehicle", "hand", "person", etc.
        private int minConsecFrames;
        private String sourceType; // "camera" or "video_file"
        private String videoFileName; // Name of video file if source is video_file
        
        public Metadata() {
            this.iou = 0.0;
            this.relativeVelocity = 0.0;
            this.detectionMode = "heuristic";
            this.objectType = "general";
            this.minConsecFrames = 0;
            this.sourceType = "camera";
            this.videoFileName = null;
        }
        
        public double getIou() { return iou; }
        public void setIou(double iou) { this.iou = iou; }
        
        public double getRelativeVelocity() { return relativeVelocity; }
        public void setRelativeVelocity(double relativeVelocity) { 
            this.relativeVelocity = relativeVelocity; 
        }
        
        public String getDetectionMode() { return detectionMode; }
        public void setDetectionMode(String detectionMode) { 
            this.detectionMode = detectionMode; 
        }
        
        public String getObjectType() { return objectType; }
        public void setObjectType(String objectType) { 
            this.objectType = objectType; 
        }
        
        public int getMinConsecFrames() { return minConsecFrames; }
        public void setMinConsecFrames(int minConsecFrames) { 
            this.minConsecFrames = minConsecFrames; 
        }
        
        public String getSourceType() { return sourceType; }
        public void setSourceType(String sourceType) { 
            this.sourceType = sourceType; 
        }
        
        public String getVideoFileName() { return videoFileName; }
        public void setVideoFileName(String videoFileName) { 
            this.videoFileName = videoFileName; 
        }
    }
}
