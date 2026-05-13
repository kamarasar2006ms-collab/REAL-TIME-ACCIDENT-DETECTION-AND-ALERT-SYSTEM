package com.smartcity.ui;

import com.smartcity.detection.CollisionDetector;
import com.smartcity.detection.ModelObjectDetector;
import com.smartcity.detection.HandDetector;
import com.smartcity.detection.HandCollisionDetector;
import com.smartcity.model.DetectedEvent;
import com.smartcity.model.RealTimeAccidentAlert;
import com.smartcity.network.JsonAlertSender;
import com.smartcity.util.Utils;
import org.opencv.core.*;
import org.opencv.imgproc.Imgproc;
import org.opencv.videoio.VideoCapture;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.*;
import javax.swing.border.TitledBorder;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.*;
import java.awt.event.ItemEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Real-time camera detection panel for live accident detection.
 * Captures frames from laptop camera and detects collisions in real-time.
 */
public class RealTimeDetectorPanel extends JPanel {
    private static final Logger logger = LoggerFactory.getLogger(RealTimeDetectorPanel.class);
    
    // UI Components
    private JComboBox<String> cameraComboBox;
    private JButton startButton, pauseButton, stopButton, browseVideoButton;
    private JCheckBox modelDetectionCheckBox, autoSendCheckBox, handDetectionCheckBox;
    private JSpinner frameStepSpinner, iouThresholdSpinner, velocityThresholdSpinner;
    private JSpinner minConsecFramesSpinner, cooldownSecondsSpinner;
    private JSpinner handIouThresholdSpinner, handMotionThresholdSpinner, handMinConsecFramesSpinner;
    private JLabel videoPreviewLabel, statusLabel, fpsLabel;
    private JTextField receiverHostField, receiverPortField, videoPathField;
    private DefaultListModel<DetectedEventItem> eventListModel;
    private JList<DetectedEventItem> eventList;
    private String videoFilePath = null;
    private boolean isUsingVideoFile = false;
    
    // Processing
    private ExecutorService executor;
    private Future<?> captureTask;
    private VideoCapture camera;
    private CollisionDetector collisionDetector;
    private ModelObjectDetector modelDetector;
    private HandDetector handDetector;
    private HandCollisionDetector handCollisionDetector;
    private JsonAlertSender alertSender;
    
    // State
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final AtomicBoolean paused = new AtomicBoolean(false);
    private final AtomicInteger frameCounter = new AtomicInteger(0);
    private final Map<String, Long> cooldownMap = new HashMap<>();
    private long lastFrameTime = 0;
    private double currentFps = 0.0;
    
    public RealTimeDetectorPanel() {
        setLayout(new BorderLayout(10, 10));
        setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        
        initializeComponents();
        layoutComponents();
        attachListeners();
        
        executor = Executors.newSingleThreadExecutor();
    }
    
    private void initializeComponents() {
        // Camera selection
        cameraComboBox = new JComboBox<>(new String[]{"Camera 0", "Camera 1", "Video File"});
        
        // Control buttons
        startButton = new JButton("Start Detection");
        pauseButton = new JButton("Pause");
        pauseButton.setEnabled(false);
        stopButton = new JButton("Stop");
        stopButton.setEnabled(false);
        browseVideoButton = new JButton("Browse...");
        browseVideoButton.setVisible(true);
        
        // Video path field
        videoPathField = new JTextField(30);
        videoPathField.setEditable(false);
        
        // Detection options
        modelDetectionCheckBox = new JCheckBox("Model-based detection", true);
        autoSendCheckBox = new JCheckBox("Auto-send Alert", true);
        handDetectionCheckBox = new JCheckBox("Detect Small Object Collisions", true);
        
        // Configuration spinners
        frameStepSpinner = new JSpinner(new SpinnerNumberModel(1, 1, 5, 1));
        iouThresholdSpinner = new JSpinner(new SpinnerNumberModel(0.2, 0.05, 0.8, 0.05));
        velocityThresholdSpinner = new JSpinner(new SpinnerNumberModel(10.0, 1.0, 50.0, 1.0));
        minConsecFramesSpinner = new JSpinner(new SpinnerNumberModel(2, 1, 10, 1));
        cooldownSecondsSpinner = new JSpinner(new SpinnerNumberModel(2, 1, 10, 1));
        
        // Hand detection spinners
        handIouThresholdSpinner = new JSpinner(new SpinnerNumberModel(0.15, 0.05, 0.6, 0.05));
        handMotionThresholdSpinner = new JSpinner(new SpinnerNumberModel(3.0, 0.5, 15.0, 0.5));
        handMinConsecFramesSpinner = new JSpinner(new SpinnerNumberModel(3, 1, 10, 1));
        
        // Video preview
        videoPreviewLabel = new JLabel();
        videoPreviewLabel.setPreferredSize(new Dimension(640, 480));
        videoPreviewLabel.setHorizontalAlignment(JLabel.CENTER);
        videoPreviewLabel.setVerticalAlignment(JLabel.CENTER);
        videoPreviewLabel.setBorder(BorderFactory.createLineBorder(Color.GRAY, 2));
        videoPreviewLabel.setText("Camera Preview (Not Started)");
        
        // Status labels
        statusLabel = new JLabel("Status: Ready");
        fpsLabel = new JLabel("FPS: 0.0");
        
        // Receiver configuration
        receiverHostField = new JTextField("localhost", 15);
        receiverPortField = new JTextField("9090", 6);
        
        // Event list
        eventListModel = new DefaultListModel<>();
        eventList = new JList<>(eventListModel);
        eventList.setCellRenderer(new EventListRenderer());
    }
    
    private void layoutComponents() {
        // Top control panel
        JPanel controlPanel = new JPanel(new FlowLayout(FlowLayout.LEFT));
        controlPanel.add(new JLabel("Source:"));
        controlPanel.add(cameraComboBox);
        controlPanel.add(Box.createHorizontalStrut(10));
        controlPanel.add(startButton);
        controlPanel.add(pauseButton);
        controlPanel.add(stopButton);
        controlPanel.add(Box.createHorizontalStrut(20));
        controlPanel.add(fpsLabel);
        
        // Video path panel (shows selected video file path)
        JPanel videoPathPanel = new JPanel(new FlowLayout(FlowLayout.LEFT));
        videoPathPanel.add(new JLabel("Video:"));
        videoPathPanel.add(videoPathField);
        videoPathPanel.add(browseVideoButton);
        
        // Combined top panel
        JPanel topPanel = new JPanel(new BorderLayout());
        topPanel.add(controlPanel, BorderLayout.NORTH);
        topPanel.add(videoPathPanel, BorderLayout.SOUTH);
        
        // Configuration panel
        JPanel configPanel = new JPanel(new GridLayout(9, 2, 5, 5));
        configPanel.setBorder(new TitledBorder("Detection Configuration"));
        
        configPanel.add(modelDetectionCheckBox);
        configPanel.add(autoSendCheckBox);
        
        configPanel.add(new JLabel("Frame Step:"));
        configPanel.add(frameStepSpinner);
        
        configPanel.add(new JLabel("IOU Threshold:"));
        configPanel.add(iouThresholdSpinner);
        
        configPanel.add(new JLabel("Velocity Threshold:"));
        configPanel.add(velocityThresholdSpinner);
        
        configPanel.add(new JLabel("Min Consecutive Frames:"));
        configPanel.add(minConsecFramesSpinner);
        
        configPanel.add(new JLabel("Cooldown (seconds):"));
        configPanel.add(cooldownSecondsSpinner);
        
        // Hand detection section
        JPanel handSection = new JPanel(new GridLayout(3, 2, 5, 5));
        handSection.setBorder(new TitledBorder("Small Object Collision Detection"));
        
        handSection.add(handDetectionCheckBox);
        handSection.add(new JLabel(""));
        
        handSection.add(new JLabel("Small Object IOU Thresh..."));
        handSection.add(handIouThresholdSpinner);
        
        handSection.add(new JLabel("Small Object Motion Thr..."));
        handSection.add(handMotionThresholdSpinner);
        
        handSection.add(new JLabel("Small Object Min Consec..."));
        handSection.add(handMinConsecFramesSpinner);
        
        // Receiver panel
        JPanel receiverPanel = new JPanel(new FlowLayout(FlowLayout.LEFT));
        receiverPanel.setBorder(new TitledBorder("Alert Receiver"));
        receiverPanel.add(new JLabel("Host:"));
        receiverPanel.add(receiverHostField);
        receiverPanel.add(new JLabel("Port:"));
        receiverPanel.add(receiverPortField);
        
        // Left side panel
        JPanel leftPanel = new JPanel(new BorderLayout());
        JPanel topLeftPanel = new JPanel(new BorderLayout());
        topLeftPanel.add(configPanel, BorderLayout.NORTH);
        topLeftPanel.add(handSection, BorderLayout.CENTER);
        leftPanel.add(topLeftPanel, BorderLayout.NORTH);
        leftPanel.add(receiverPanel, BorderLayout.CENTER);
        
        // Right side - video preview
        JPanel previewPanel = new JPanel(new BorderLayout());
        previewPanel.add(videoPreviewLabel, BorderLayout.CENTER);
        
        // Bottom - event list
        JPanel eventPanel = new JPanel(new BorderLayout());
        eventPanel.setBorder(new TitledBorder("Detected Events"));
        eventPanel.add(new JScrollPane(eventList), BorderLayout.CENTER);
        eventPanel.setPreferredSize(new Dimension(0, 150));
        
        // Status bar
        JPanel statusBar = new JPanel(new FlowLayout(FlowLayout.LEFT));
        statusBar.add(statusLabel);
        
        // Assemble main layout
        add(topPanel, BorderLayout.NORTH);
        
        JSplitPane splitPane = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, leftPanel, previewPanel);
        splitPane.setDividerLocation(300);
        add(splitPane, BorderLayout.CENTER);
        
        JPanel bottomPanel = new JPanel(new BorderLayout());
        bottomPanel.add(eventPanel, BorderLayout.CENTER);
        bottomPanel.add(statusBar, BorderLayout.SOUTH);
        add(bottomPanel, BorderLayout.SOUTH);
    }
    
    private void attachListeners() {
        startButton.addActionListener(e -> startDetection());
        pauseButton.addActionListener(e -> togglePause());
        stopButton.addActionListener(e -> stopDetection());
        browseVideoButton.addActionListener(e -> browseVideoFile());
        cameraComboBox.addItemListener(e -> {
            if (e.getStateChange() == ItemEvent.SELECTED) {
                updateSourceControls();
            }
        });
        updateSourceControls();
    }
    
    private void startDetection() {
        if (running.get()) {
            return;
        }
        
        int sourceIndex = cameraComboBox.getSelectedIndex();

        if (sourceIndex == 2) {
            if (videoFilePath == null || videoFilePath.trim().isEmpty()) {
                JOptionPane.showMessageDialog(this,
                    "Please select a video file first.",
                    "Video Required",
                    JOptionPane.WARNING_MESSAGE);
                return;
            }

            camera = new VideoCapture(videoFilePath);
            if (!camera.isOpened()) {
                JOptionPane.showMessageDialog(this,
                    "Failed to open video file: " + videoFilePath,
                    "Video Error",
                    JOptionPane.ERROR_MESSAGE);
                return;
            }
            logger.info("Opened video file: {}", videoFilePath);
            isUsingVideoFile = true;
        } else {
            camera = new VideoCapture(sourceIndex);
            if (!camera.isOpened()) {
                JOptionPane.showMessageDialog(this,
                    "Failed to open camera " + sourceIndex,
                    "Camera Error",
                    JOptionPane.ERROR_MESSAGE);
                return;
            }
            logger.info("Opened camera {}", sourceIndex);
            isUsingVideoFile = false;
        }
        
        // Initialize detectors
        initializeDetectors();
        
        // Initialize alert sender
        String host = receiverHostField.getText().trim();
        int port = Integer.parseInt(receiverPortField.getText().trim());
        alertSender = new JsonAlertSender(host, port);
        
        // Reset state
        running.set(true);
        paused.set(false);
        frameCounter.set(0);
        cooldownMap.clear();
        eventListModel.clear();
        
        // Update UI
        startButton.setEnabled(false);
        pauseButton.setEnabled(true);
        stopButton.setEnabled(true);
        cameraComboBox.setEnabled(false);
        browseVideoButton.setEnabled(false);
        statusLabel.setText("Status: Running");
        
        // Start capture task
        captureTask = executor.submit(this::captureLoop);
        
        String sourceName = isUsingVideoFile ? videoFilePath : ("Camera " + sourceIndex);
        logger.info("Real-time detection started on: {}", sourceName);
    }
    
    private void togglePause() {
        boolean isPaused = paused.get();
        paused.set(!isPaused);
        pauseButton.setText(isPaused ? "Pause" : "Resume");
        statusLabel.setText(isPaused ? "Status: Running" : "Status: Paused");
    }
    
    private void stopDetection() {
        running.set(false);
        
        if (captureTask != null) {
            captureTask.cancel(true);
        }
        
        if (camera != null && camera.isOpened()) {
            camera.release();
        }
        
        if (alertSender != null) {
            alertSender.shutdown();
        }
        
        // Update UI
        startButton.setEnabled(true);
        pauseButton.setEnabled(false);
        stopButton.setEnabled(false);
        cameraComboBox.setEnabled(true);
        browseVideoButton.setEnabled(cameraComboBox.getSelectedIndex() == 2);
        pauseButton.setText("Pause");
        statusLabel.setText("Status: Stopped");
        videoPreviewLabel.setIcon(null);
        videoPreviewLabel.setText("Camera Preview (Stopped)");
        
        logger.info("Real-time detection stopped");
    }
    
    private void initializeDetectors() {
        // Get configuration
        double iouThreshold = (Double) iouThresholdSpinner.getValue();
        double velocityThreshold = (Double) velocityThresholdSpinner.getValue();
        
        // Initialize collision detector
        collisionDetector = new CollisionDetector();
        collisionDetector.setMinContourArea(300.0);
        collisionDetector.setIouThreshold(iouThreshold);
        collisionDetector.setVelocityThreshold(velocityThreshold);
        collisionDetector.setConsecutiveFramesRequired((Integer) minConsecFramesSpinner.getValue());
        collisionDetector.setMaxDistanceTrack(150.0);
        
        // Initialize model detector if enabled
        if (modelDetectionCheckBox.isSelected()) {
            try {
                File modelFile = findModelFile();
                File classNamesFile = new File("models/coco.names");
                if (modelFile != null && modelFile.exists()) {
                    modelDetector = new ModelObjectDetector(
                        modelFile.getAbsolutePath(),
                        "",  // No config for ONNX
                        classNamesFile.exists() ? classNamesFile.getAbsolutePath() : "",
                        false  // GPU disabled by default
                    );
                    modelDetector.setConfidenceThreshold(0.35f);
                    modelDetector.setNmsThreshold(0.45f);
                    logger.info("Model detector initialized using {}", modelFile.getName());
                } else {
                    logger.warn("Model file not found in models folder, using heuristic detection only");
                    modelDetector = null;
                }
            } catch (Exception e) {
                logger.error("Failed to initialize model detector", e);
                modelDetector = null;
            }
        }
        
        // Initialize hand detector if enabled
        if (handDetectionCheckBox.isSelected()) {
            try {
                File handModelFile = new File("models/hand_detector.onnx");
                if (handModelFile.exists()) {
                    handDetector = new HandDetector();
                    handDetector.loadModel(handModelFile.getAbsolutePath(), false);
                    logger.info("Hand detector initialized");
                    
                    // Initialize hand collision detector
                    double handIouThreshold = (Double) handIouThresholdSpinner.getValue();
                    double handMotionThreshold = (Double) handMotionThresholdSpinner.getValue();
                    int handMinConsecFrames = (Integer) handMinConsecFramesSpinner.getValue();
                    int cooldownFrames = (Integer) cooldownSecondsSpinner.getValue() * 30; // Assume 30 FPS
                    
                    handCollisionDetector = new HandCollisionDetector(
                        handIouThreshold,
                        handMotionThreshold,
                        handMinConsecFrames,
                        cooldownFrames
                    );
                    logger.info("Hand collision detector initialized (IOU={}, Motion={}, MinFrames={}, Cooldown={})",
                        handIouThreshold, handMotionThreshold, handMinConsecFrames, cooldownFrames);
                } else {
                    logger.warn("Hand model file not found at {}, hand detection disabled", 
                        handModelFile.getAbsolutePath());
                    handDetector = null;
                    handCollisionDetector = null;
                }
            } catch (Exception e) {
                logger.error("Failed to initialize hand detector", e);
                handDetector = null;
                handCollisionDetector = null;
            }
        } else {
            handDetector = null;
            handCollisionDetector = null;
        }
    }
    
    private void captureLoop() {
        Mat frame = new Mat();
        Mat displayFrame = new Mat();
        int frameStep = (Integer) frameStepSpinner.getValue();
        
        while (running.get() && !Thread.currentThread().isInterrupted()) {
            try {
                if (paused.get()) {
                    Thread.sleep(100);
                    continue;
                }
                
                // Capture frame
                if (!camera.read(frame) || frame.empty()) {
                    logger.warn("Failed to read frame from camera");
                    break; // Exit loop when video ends
                }
                
                int currentFrame = frameCounter.incrementAndGet();
                
                // Update FPS
                updateFps();
                
                if (currentFrame % frameStep == 0) {
                    frame.copyTo(displayFrame);
                    processFrame(displayFrame, currentFrame);
                }
                
                // Display frame
                BufferedImage bufferedImage = Utils.matToBufferedImage(displayFrame.empty() ? frame : displayFrame);
                if (bufferedImage != null) {
                    SwingUtilities.invokeLater(() -> {
                        ImageIcon icon = new ImageIcon(bufferedImage);
                        videoPreviewLabel.setIcon(icon);
                        videoPreviewLabel.setText(null);
                    });
                }
                
                // Small delay to avoid overwhelming CPU
                Thread.sleep(10);
                
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            } catch (Exception e) {
                logger.error("Error in capture loop", e);
            }
        }
        
        frame.release();
        displayFrame.release();
    }
    
    private void processFrame(Mat frame, int frameIndex) {
        List<DetectedEvent> events = new ArrayList<>();
        List<DetectedEvent> allDetections = new ArrayList<>();
        
        // Run detection
        if (modelDetector != null) {
            List<DetectedEvent> modelEvents = modelDetector.processFrame(frame, frameIndex);
            allDetections.addAll(modelEvents);
            events.addAll(modelEvents);
        }
        List<DetectedEvent> heuristicEvents = collisionDetector.processFrame(frame, frameIndex);
        allDetections.addAll(heuristicEvents);
        // Only add confirmed collisions (2+ objects)
        for (DetectedEvent evt : heuristicEvents) {
            if (evt.getBoundingBoxes().size() >= 2) {
                events.add(evt);
            }
        }
        
        // Hand detection and collision checking
        HandCollisionDetector.HandCollisionEvent handCollisionEvent = null;
        List<HandCollisionDetector.DetectedObject> handDetections = new ArrayList<>();
        if (handDetector != null && handCollisionDetector != null) {
            handDetections = handDetector.detectHands(frame);
            if (!handDetections.isEmpty()) {
                Optional<HandCollisionDetector.HandCollisionEvent> handEventOpt = 
                    handCollisionDetector.updateAndCheck(handDetections, frame, frameIndex, System.currentTimeMillis());
                if (handEventOpt.isPresent()) {
                    handCollisionEvent = handEventOpt.get();
                }
            }
        }
        
        // Draw all detections in green first
        for (DetectedEvent event : allDetections) {
            for (DetectedEvent.BoundingBox box : event.getBoundingBoxes()) {
                Rect rect = new Rect(box.getX(), box.getY(), box.getWidth(), box.getHeight());
                Imgproc.rectangle(frame, rect, new Scalar(0, 255, 0), 2);
                Imgproc.putText(frame, 
                    box.getLabel() + " " + String.format("%.2f", box.getConfidence()), 
                    new org.opencv.core.Point(rect.x, rect.y - 5),
                    Imgproc.FONT_HERSHEY_SIMPLEX, 0.5, new Scalar(0, 255, 0), 1);
            }
        }
        
        // Draw collision events in red (overlay green)
        for (DetectedEvent event : events) {
            if (event.getBoundingBoxes().size() >= 2) {
                for (DetectedEvent.BoundingBox box : event.getBoundingBoxes()) {
                    Rect rect = new Rect(box.getX(), box.getY(), box.getWidth(), box.getHeight());
                    Imgproc.rectangle(frame, rect, new Scalar(0, 0, 255), 3); // Red, thicker
                    Imgproc.putText(frame, 
                        "COLLISION: " + box.getLabel(), 
                        new org.opencv.core.Point(rect.x, rect.y - 5),
                        Imgproc.FONT_HERSHEY_SIMPLEX, 0.6, new Scalar(0, 0, 255), 2);
                }
                
                // Draw "ACCIDENT DETECTED" banner
                String banner = "ACCIDENT DETECTED!";
                int[] baseLine = new int[1];
                Size textSize = Imgproc.getTextSize(banner, Imgproc.FONT_HERSHEY_SIMPLEX, 1.2, 2, baseLine);
                int x = (frame.width() - (int)textSize.width) / 2;
                int y = 50;
                
                Imgproc.rectangle(frame, 
                    new org.opencv.core.Point(x - 10, y - (int)textSize.height - 10),
                    new org.opencv.core.Point(x + (int)textSize.width + 10, y + 10),
                    new Scalar(0, 0, 255), -1);
                
                Imgproc.putText(frame, banner, 
                    new org.opencv.core.Point(x, y),
                    Imgproc.FONT_HERSHEY_SIMPLEX, 1.2, new Scalar(255, 255, 255), 2);
            }
        }
        
        // Draw bounding boxes for hand detections (green initially)
        for (HandCollisionDetector.DetectedObject handObj : handDetections) {
            Rect rect = handObj.bbox;
            Imgproc.rectangle(frame, rect, new Scalar(0, 255, 0), 2); // Green
            Imgproc.putText(frame, 
                "Hand " + String.format("%.2f", handObj.confidence), 
                new org.opencv.core.Point(rect.x, rect.y - 5),
                Imgproc.FONT_HERSHEY_SIMPLEX, 0.5, new Scalar(0, 255, 0), 1);
        }
        
        // Draw hand collision badge if detected
        if (handCollisionEvent != null) {
            // Overlay red boxes on colliding hands (will override green)
            Rect rectA = handCollisionEvent.handA.getCurrentBbox();
            Rect rectB = handCollisionEvent.handB.getCurrentBbox();
            
            Imgproc.rectangle(frame, rectA, new Scalar(0, 0, 255), 3); // Red, thick
            Imgproc.rectangle(frame, rectB, new Scalar(0, 0, 255), 3);
            
            // Add collision labels
            Imgproc.putText(frame, 
                "HAND COLLISION", 
                new org.opencv.core.Point(rectA.x, rectA.y - 5),
                Imgproc.FONT_HERSHEY_SIMPLEX, 0.6, new Scalar(0, 0, 255), 2);
            
            // Draw "HAND COLLISION" badge at top center
            String badge = "HAND COLLISION DETECTED";
            int[] baseLine = new int[1];
            Size textSize = Imgproc.getTextSize(badge, Imgproc.FONT_HERSHEY_SIMPLEX, 1.0, 2, baseLine);
            int x = (frame.width() - (int)textSize.width) / 2;
            int y = 50;
            
            // Draw background rectangle
            Imgproc.rectangle(frame, 
                new org.opencv.core.Point(x - 10, y - (int)textSize.height - 10),
                new org.opencv.core.Point(x + (int)textSize.width + 10, y + 10),
                new Scalar(0, 0, 255), -1); // Red background
            
            // Draw text
            Imgproc.putText(frame, badge, 
                new org.opencv.core.Point(x, y),
                Imgproc.FONT_HERSHEY_SIMPLEX, 1.0, new Scalar(255, 255, 255), 2);
        }
        
        // Check for validated collisions
        checkAndSendAlerts(events, handCollisionEvent, frame, frameIndex);
    }
    
    private void checkAndSendAlerts(List<DetectedEvent> events, 
                                    HandCollisionDetector.HandCollisionEvent handCollisionEvent,
                                    Mat frame, int frameIndex) {
        long currentTime = System.currentTimeMillis();
        int cooldownMs = (Integer) cooldownSecondsSpinner.getValue() * 1000;
        
        // Process hand collision event first
        if (handCollisionEvent != null) {
            String handEventKey = "hand_collision_" + frameIndex;
            
            // Check cooldown
            Long lastEventTime = cooldownMap.get(handEventKey);
            if (lastEventTime == null || (currentTime - lastEventTime) >= cooldownMs) {
                cooldownMap.put(handEventKey, currentTime);
                
                // Create hand collision alert
                RealTimeAccidentAlert handAlert = createHandCollisionAlert(handCollisionEvent, frame, frameIndex);
                
                // Add to UI list
                addHandEventToList(handCollisionEvent, handAlert);
                
                // Send alert if auto-send is enabled
                if (autoSendCheckBox.isSelected()) {
                    sendAlert(handAlert);
                }
            }
        }
        
        // Process regular collision events
        for (DetectedEvent event : events) {
            if (event.getBoundingBoxes().size() < 2) {
                continue; // Need at least 2 objects for collision
            }
            
            // Generate event key for cooldown
            String eventKey = generateEventKey(event);
            
            // Check cooldown
            Long lastEventTime = cooldownMap.get(eventKey);
            if (lastEventTime != null && (currentTime - lastEventTime) < cooldownMs) {
                continue; // Still in cooldown
            }
            
            // Validated collision detected!
            cooldownMap.put(eventKey, currentTime);
            
            // Create alert
            RealTimeAccidentAlert alert = createAlert(event, frame, frameIndex);
            
            // Add to UI list
            addEventToList(event, alert);
            
            // Send alert if auto-send is enabled
            if (autoSendCheckBox.isSelected()) {
                sendAlert(alert);
            }
        }
    }
    
    private RealTimeAccidentAlert createAlert(DetectedEvent event, Mat frame, int frameIndex) {
        RealTimeAccidentAlert alert = new RealTimeAccidentAlert();
        alert.setCameraId(cameraComboBox.getSelectedIndex());
        alert.setFrameIndex(frameIndex);
        alert.setEventStartTimestamp(System.currentTimeMillis());
        alert.setEventEndTimestamp(System.currentTimeMillis());
        
        // Encode frame to Base64
        byte[] jpgBytes = Utils.matToJpgBytes(frame);
        alert.setTopImageBase64(Utils.encodeBase64(jpgBytes));
        
        // Add detected objects
        int objId = 0;
        for (DetectedEvent.BoundingBox box : event.getBoundingBoxes()) {
            RealTimeAccidentAlert.DetectedObject obj = new RealTimeAccidentAlert.DetectedObject(
                objId++,
                box.getLabel(),
                box.getConfidence(),
                box.getX(),
                box.getY(),
                box.getWidth(),
                box.getHeight()
            );
            alert.getObjects().add(obj);
        }
        
        // Set metadata
        alert.getMeta().setDetectionMode(modelDetectionCheckBox.isSelected() ? "model+heuristic" : "heuristic");
        
        // Add video file information if using video file
        if (isUsingVideoFile && videoFilePath != null) {
            File videoFile = new File(videoFilePath);
            alert.getMeta().setSourceType("video_file");
            alert.getMeta().setVideoFileName(videoFile.getName());
        } else {
            alert.getMeta().setSourceType("camera");
        }
        
        // Set default location for Camera 1
        if (cameraComboBox.getSelectedIndex() == 1) {
            alert.getLocation().setLat(11.055438024445147);
            alert.getLocation().setLon(78.04850623254687);
        }
        
        return alert;
    }
    
    private RealTimeAccidentAlert createHandCollisionAlert(HandCollisionDetector.HandCollisionEvent handEvent, 
                                                           Mat frame, int frameIndex) {
        RealTimeAccidentAlert alert = new RealTimeAccidentAlert();
        alert.setEventType("hand_collision");
        alert.setCameraId(cameraComboBox.getSelectedIndex());
        alert.setFrameIndex(frameIndex);
        alert.setEventStartTimestamp(handEvent.timestamp);
        alert.setEventEndTimestamp(handEvent.timestamp);
        
        // Encode frame to Base64
        byte[] jpgBytes = Utils.matToJpgBytes(frame);
        alert.setTopImageBase64(Utils.encodeBase64(jpgBytes));
        
        // Add hand objects
        RealTimeAccidentAlert.DetectedObject handA = new RealTimeAccidentAlert.DetectedObject(
            handEvent.handA.getId(),
            handEvent.handA.getLabel(),
            handEvent.handA.getConfidence(),
            handEvent.handA.getCurrentBbox().x,
            handEvent.handA.getCurrentBbox().y,
            handEvent.handA.getCurrentBbox().width,
            handEvent.handA.getCurrentBbox().height
        );
        alert.getObjects().add(handA);
        
        RealTimeAccidentAlert.DetectedObject handB = new RealTimeAccidentAlert.DetectedObject(
            handEvent.handB.getId(),
            handEvent.handB.getLabel(),
            handEvent.handB.getConfidence(),
            handEvent.handB.getCurrentBbox().x,
            handEvent.handB.getCurrentBbox().y,
            handEvent.handB.getCurrentBbox().width,
            handEvent.handB.getCurrentBbox().height
        );
        alert.getObjects().add(handB);
        
        // Set metadata
        alert.getMeta().setObjectType("hand");
        alert.getMeta().setIou(handEvent.iou);
        alert.getMeta().setRelativeVelocity(handEvent.relativeMotion);
        alert.getMeta().setDetectionMode("optical_flow");
        alert.getMeta().setMinConsecFrames((Integer) handMinConsecFramesSpinner.getValue());
        
        // Set default location for Camera 1
        if (cameraComboBox.getSelectedIndex() == 1) {
            alert.getLocation().setLat(11.055438024445147);
            alert.getLocation().setLon(78.04850623254687);
        }
        
        return alert;
    }
    
    private void addHandEventToList(HandCollisionDetector.HandCollisionEvent handEvent, 
                                     RealTimeAccidentAlert alert) {
        SwingUtilities.invokeLater(() -> {
            // Create a DetectedEvent wrapper for display
            DetectedEvent displayEvent = new DetectedEvent();
            displayEvent.setConfidence(0.9);
            displayEvent.setDetectionMethod("Hand Collision (Optical Flow)");
            
            DetectedEventItem item = new DetectedEventItem(displayEvent, alert);
            eventListModel.add(0, item); // Add to top
            
            // Keep only last 20 events
            while (eventListModel.size() > 20) {
                eventListModel.remove(eventListModel.size() - 1);
            }
        });
    }
    
    private void sendAlert(RealTimeAccidentAlert alert) {
        alertSender.sendAlertAsync(alert, new JsonAlertSender.SendCallback() {
            @Override
            public void onSuccess(RealTimeAccidentAlert alert) {
                SwingUtilities.invokeLater(() -> {
                    statusLabel.setText("Status: Alert sent - " + alert.getAlertId());
                    logger.info("Alert sent successfully: {}", alert.getAlertId());
                });
            }
            
            @Override
            public void onFailure(RealTimeAccidentAlert alert, Exception error) {
                SwingUtilities.invokeLater(() -> {
                    statusLabel.setText("Status: Failed to send alert - " + error.getMessage());
                    logger.error("Failed to send alert: {}", alert.getAlertId(), error);
                });
            }
        });
    }
    
    private void addEventToList(DetectedEvent event, RealTimeAccidentAlert alert) {
        SwingUtilities.invokeLater(() -> {
            DetectedEventItem item = new DetectedEventItem(event, alert);
            eventListModel.add(0, item); // Add to top
            
            // Keep only last 20 events
            while (eventListModel.size() > 20) {
                eventListModel.remove(eventListModel.size() - 1);
            }
        });
    }
    
    private String generateEventKey(DetectedEvent event) {
        // Generate key based on event location and objects
        StringBuilder key = new StringBuilder();
        for (DetectedEvent.BoundingBox box : event.getBoundingBoxes()) {
            key.append(box.getX()).append("-").append(box.getY()).append(":");
        }
        return key.toString();
    }
    
    private void updateFps() {
        long currentTime = System.currentTimeMillis();
        if (lastFrameTime > 0) {
            double deltaTime = (currentTime - lastFrameTime) / 1000.0;
            if (deltaTime > 0) {
                currentFps = 0.9 * currentFps + 0.1 * (1.0 / deltaTime);
                SwingUtilities.invokeLater(() -> 
                    fpsLabel.setText(String.format("FPS: %.1f", currentFps)));
            }
        }
        lastFrameTime = currentTime;
    }

    private void updateSourceControls() {
        boolean isVideo = cameraComboBox.getSelectedIndex() == 2;
        browseVideoButton.setEnabled(isVideo);
        videoPathField.setEnabled(isVideo);
    }

    private void browseVideoFile() {
        JFileChooser fileChooser = new JFileChooser();
        fileChooser.setDialogTitle("Select Video File");
        FileNameExtensionFilter filter = new FileNameExtensionFilter(
            "Video Files", "mp4", "avi", "mov", "mkv", "flv", "wmv");
        fileChooser.setFileFilter(filter);

        if (fileChooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            File selectedFile = fileChooser.getSelectedFile();
            videoFilePath = selectedFile.getAbsolutePath();
            videoPathField.setText(videoFilePath);
        }
    }

    private File findModelFile() {
        File modelsDir = new File("models");
        if (!modelsDir.exists() || !modelsDir.isDirectory()) {
            return null;
        }

        String[] preferredNames = new String[]{
            "yolov5n.onnx",
            "yolov8n.onnx",
            "accident.onnx",
            "vehicle.onnx"
        };

        for (String name : preferredNames) {
            File candidate = new File(modelsDir, name);
            if (candidate.exists() && candidate.isFile()) {
                return candidate;
            }
        }

        File[] anyOnnx = modelsDir.listFiles((dir, name) -> name.toLowerCase().endsWith(".onnx"));
        if (anyOnnx != null && anyOnnx.length > 0) {
            return anyOnnx[0];
        }

        return null;
    }
    
    
    // Inner classes
    private static class DetectedEventItem {
        final DetectedEvent event;
        final RealTimeAccidentAlert alert;
        
        DetectedEventItem(DetectedEvent event, RealTimeAccidentAlert alert) {
            this.event = event;
            this.alert = alert;
        }
        
        @Override
        public String toString() {
            DateTimeFormatter formatter = DateTimeFormatter.ofPattern("HH:mm:ss")
                .withZone(ZoneId.systemDefault());
            String time = formatter.format(Instant.ofEpochMilli(alert.getTimestamp()));
            return String.format("[%s] Event %s - %d objects detected", 
                time, alert.getAlertId().substring(0, 8), alert.getObjects().size());
        }
    }
    
    private static class EventListRenderer extends DefaultListCellRenderer {
        @Override
        public Component getListCellRendererComponent(JList<?> list, Object value, 
                int index, boolean isSelected, boolean cellHasFocus) {
            super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
            
            if (value instanceof DetectedEventItem) {
                DetectedEventItem item = (DetectedEventItem) value;
                setText(item.toString());
                setFont(new Font("Monospaced", Font.PLAIN, 11));
            }
            
            return this;
        }
    }
    
    public void cleanup() {
        stopDetection();
        if (executor != null) {
            executor.shutdown();
        }
    }
}
