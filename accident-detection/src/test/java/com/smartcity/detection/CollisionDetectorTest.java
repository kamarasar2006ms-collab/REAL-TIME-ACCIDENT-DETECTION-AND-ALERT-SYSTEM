package com.smartcity.detection;

import com.smartcity.model.DetectedEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.opencv.core.*;
import org.opencv.imgproc.Imgproc;

import java.io.File;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests for CollisionDetector.
 */
public class CollisionDetectorTest {
    
    private CollisionDetector detector;
    
    @BeforeEach
    public void setUp() {
        try {
            System.loadLibrary(Core.NATIVE_LIBRARY_NAME);
        } catch (UnsatisfiedLinkError e) {
            File dll = new File("E:\\JAVAPROJECT\\opencv\\build\\java\\x64\\opencv_java4120.dll");
            if (dll.exists()) {
                System.load(dll.getAbsolutePath());
            } else {
                throw e;
            }
        }
        detector = new CollisionDetector();
    }
    
    @Test
    public void testDetectorInitialization() {
        assertNotNull(detector, "Detector should be initialized");
    }
    
    @Test
    public void testProcessEmptyFrame() {
        Mat emptyFrame = new Mat(480, 640, CvType.CV_8UC3, new Scalar(0, 0, 0));
        List<DetectedEvent> events = detector.processFrame(emptyFrame, 0);
        
        assertNotNull(events, "Events list should not be null");
        assertTrue(events.isEmpty(), "No events should be detected in empty frame");
        
        emptyFrame.release();
    }
    
    @Test
    public void testProcessFrameWithMovingObjects() {
        // Create frame with two moving rectangles
        Mat frame1 = new Mat(480, 640, CvType.CV_8UC3, new Scalar(128, 128, 128));
        Imgproc.rectangle(frame1, new Point(100, 100), new Point(200, 200), new Scalar(255, 0, 0), -1);
        Imgproc.rectangle(frame1, new Point(300, 100), new Point(400, 200), new Scalar(0, 255, 0), -1);
        
        List<DetectedEvent> events1 = detector.processFrame(frame1, 0);
        assertNotNull(events1);
        
        // Frame 2 - objects moving closer
        Mat frame2 = new Mat(480, 640, CvType.CV_8UC3, new Scalar(128, 128, 128));
        Imgproc.rectangle(frame2, new Point(150, 100), new Point(250, 200), new Scalar(255, 0, 0), -1);
        Imgproc.rectangle(frame2, new Point(250, 100), new Point(350, 200), new Scalar(0, 255, 0), -1);
        
        List<DetectedEvent> events2 = detector.processFrame(frame2, 1);
        assertNotNull(events2);
        
        frame1.release();
        frame2.release();
    }
    
    @Test
    public void testConfigurationThresholds() {
        // Test setting various thresholds
        detector.setMinContourArea(1000.0);
        detector.setIouThreshold(0.5);
        detector.setVelocityThreshold(20.0);
        detector.setConsecutiveFramesRequired(5);
        detector.setMaxDistanceTrack(150.0);
        
        // If no exception thrown, configuration is successful
        assertTrue(true, "Configuration should succeed without errors");
    }
    
    @Test
    public void testDetectorReset() {
        Mat frame = new Mat(480, 640, CvType.CV_8UC3, new Scalar(100, 100, 100));
        detector.processFrame(frame, 0);
        
        // Reset detector
        detector.reset();
        
        // Process again - should work without issues
        List<DetectedEvent> events = detector.processFrame(frame, 0);
        assertNotNull(events, "Detector should work after reset");
        
        frame.release();
    }
    
    @Test
    public void testMultipleFrameProcessing() {
        // Process sequence of frames
        for (int i = 0; i < 10; i++) {
            Mat frame = new Mat(480, 640, CvType.CV_8UC3, new Scalar(128, 128, 128));
            
            // Add moving object
            int x = 100 + i * 20;
            Imgproc.rectangle(frame, new Point(x, 100), new Point(x + 50, 150), 
                            new Scalar(255, 0, 0), -1);
            
            List<DetectedEvent> events = detector.processFrame(frame, i);
            assertNotNull(events, "Events should not be null for frame " + i);
            
            frame.release();
        }
    }
    
    @Test
    public void testLowContourAreaFiltering() {
        detector.setMinContourArea(5000.0); // High threshold
        
        Mat frame = new Mat(480, 640, CvType.CV_8UC3, new Scalar(128, 128, 128));
        // Add small object (should be filtered out)
        Imgproc.rectangle(frame, new Point(100, 100), new Point(110, 110), 
                        new Scalar(255, 0, 0), -1);
        
        List<DetectedEvent> events = detector.processFrame(frame, 0);
        assertTrue(events.isEmpty(), "Small objects should be filtered with high threshold");
        
        frame.release();
    }
}
