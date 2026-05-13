package com.smartcity.ui;

import com.smartcity.model.AccidentAlert;
import com.smartcity.model.DetectedEvent;
import com.smartcity.network.AlertSender;
import com.smartcity.processing.ClipExporter;
import com.smartcity.processing.VideoProcessingTask;
import org.opencv.core.Mat;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.*;
import javax.swing.border.*;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.awt.event.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;

/**
 * VideoAnalyzerPanel - Main UI for video upload and batch accident detection.
 * Features:
 * - Video file upload with file chooser
 * - Start/Pause/Cancel processing controls
 * - Real-time video preview with detection overlay
 * - Progress bar showing processing status
 * - Timeline/table of detected events
 * - Export capabilities (images, clips)
 * - Send alerts to ReceiverApp via TCP
 */
public class VideoAnalyzerPanel extends JPanel {
    private static final Logger logger = LoggerFactory.getLogger(VideoAnalyzerPanel.class);
    private static final DateTimeFormatter TIME_FORMATTER = DateTimeFormatter.ofPattern("HH:mm:ss");
    
    // UI Components
    private JTextField videoPathField;
    private JButton browseButton;
    private JButton startButton;
    private JButton pauseButton;
    private JButton cancelButton;
    private JProgressBar progressBar;
    private JLabel statusLabel;
    private JLabel videoPreviewLabel;
    private JTable eventsTable;
    private DefaultTableModel tableModel;
    private JComboBox<String> detectionModeCombo;
    private JSpinner frameStepSpinner;
    private JCheckBox autoSendCheckBox;
    private JTextField receiverHostField;
    private JTextField receiverPortField;
    
    // Processing
    private ExecutorService executorService;
    private Future<List<DetectedEvent>> processingFuture;
    private VideoProcessingTask currentTask;
    private List<DetectedEvent> detectedEvents;
    private ClipExporter clipExporter;
    private AlertSender alertSender;
    
    // Configuration
    private String currentVideoPath;
    private String outputDirectory;
    private String modelPath;
    private String configPath;
    private String classNamesPath;
    
    public VideoAnalyzerPanel() {
        this.detectedEvents = new ArrayList<>();
        this.executorService = Executors.newSingleThreadExecutor();
        this.outputDirectory = System.getProperty("user.home") + File.separator + "AccidentDetection" + File.separator + "exports";
        this.clipExporter = new ClipExporter(outputDirectory);
        
        initComponents();
        layoutComponents();
        configureDefaultModelPaths();
    }
    
    private void initComponents() {
        // Video selection
        videoPathField = new JTextField(40);
        videoPathField.setEditable(false);
        browseButton = new JButton("Browse Video");
        browseButton.addActionListener(e -> browseVideo());
        
        // Control buttons
        startButton = new JButton("Start Processing");
        startButton.setEnabled(false);
        startButton.addActionListener(e -> startProcessing());
        
        pauseButton = new JButton("Pause");
        pauseButton.setEnabled(false);
        pauseButton.addActionListener(e -> togglePause());
        
        cancelButton = new JButton("Cancel");
        cancelButton.setEnabled(false);
        cancelButton.addActionListener(e -> cancelProcessing());
        
        // Progress
        progressBar = new JProgressBar(0, 100);
        progressBar.setStringPainted(true);
        statusLabel = new JLabel("Ready. Select a video to begin.");
        
        // Video preview
        videoPreviewLabel = new JLabel("No video loaded");
        videoPreviewLabel.setPreferredSize(new Dimension(640, 480));
        videoPreviewLabel.setHorizontalAlignment(JLabel.CENTER);
        videoPreviewLabel.setBorder(BorderFactory.createLineBorder(Color.GRAY, 2));
        videoPreviewLabel.setBackground(Color.BLACK);
        videoPreviewLabel.setOpaque(true);
        
        // Detection settings
        detectionModeCombo = new JComboBox<>(new String[]{"HEURISTIC", "MODEL_BASED", "BOTH"});
        detectionModeCombo.setSelectedItem("BOTH");
        frameStepSpinner = new JSpinner(new SpinnerNumberModel(3, 1, 30, 1));
        
        // Receiver settings
        autoSendCheckBox = new JCheckBox("Auto-send to Receiver", false);
        receiverHostField = new JTextField("localhost", 15);
        receiverPortField = new JTextField("9090", 8);
        
        // Events table
        String[] columnNames = {"Event ID", "Time", "Frames", "Confidence", "Method", "Actions"};
        tableModel = new DefaultTableModel(columnNames, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return column == 5; // Only Actions column
            }
        };
        eventsTable = new JTable(tableModel);
        eventsTable.setRowHeight(30);
        eventsTable.getColumnModel().getColumn(5).setCellRenderer(new ButtonRenderer());
        eventsTable.getColumnModel().getColumn(5).setCellEditor(new ButtonEditor(new JCheckBox()));
    }
    
    private void layoutComponents() {
        setLayout(new BorderLayout(10, 10));
        setBorder(new EmptyBorder(10, 10, 10, 10));
        
        // Top panel - Video selection and controls
        JPanel topPanel = new JPanel(new BorderLayout(5, 5));
        
        JPanel videoSelectPanel = new JPanel(new FlowLayout(FlowLayout.LEFT));
        videoSelectPanel.add(new JLabel("Video File:"));
        videoSelectPanel.add(videoPathField);
        videoSelectPanel.add(browseButton);
        
        JPanel controlPanel = new JPanel(new FlowLayout(FlowLayout.LEFT));
        controlPanel.add(startButton);
        controlPanel.add(pauseButton);
        controlPanel.add(cancelButton);
        controlPanel.add(new JLabel("  |  Detection Mode:"));
        controlPanel.add(detectionModeCombo);
        controlPanel.add(new JLabel("  Frame Step:"));
        controlPanel.add(frameStepSpinner);
        
        topPanel.add(videoSelectPanel, BorderLayout.NORTH);
        topPanel.add(controlPanel, BorderLayout.CENTER);
        
        // Progress panel
        JPanel progressPanel = new JPanel(new BorderLayout(5, 5));
        progressPanel.setBorder(new TitledBorder("Processing Status"));
        progressPanel.add(progressBar, BorderLayout.NORTH);
        progressPanel.add(statusLabel, BorderLayout.CENTER);
        
        topPanel.add(progressPanel, BorderLayout.SOUTH);
        
        // Center panel - Video preview and events
        JPanel centerPanel = new JPanel(new GridLayout(1, 2, 10, 0));
        
        JPanel previewPanel = new JPanel(new BorderLayout());
        previewPanel.setBorder(new TitledBorder("Video Preview"));
        previewPanel.add(new JScrollPane(videoPreviewLabel), BorderLayout.CENTER);
        
        JPanel eventsPanel = new JPanel(new BorderLayout());
        eventsPanel.setBorder(new TitledBorder("Detected Events"));
        eventsPanel.add(new JScrollPane(eventsTable), BorderLayout.CENTER);
        
        centerPanel.add(previewPanel);
        centerPanel.add(eventsPanel);
        
        // Bottom panel - Receiver settings
        JPanel bottomPanel = new JPanel(new FlowLayout(FlowLayout.LEFT));
        bottomPanel.setBorder(new TitledBorder("Receiver Settings"));
        bottomPanel.add(autoSendCheckBox);
        bottomPanel.add(new JLabel("  Host:"));
        bottomPanel.add(receiverHostField);
        bottomPanel.add(new JLabel("  Port:"));
        bottomPanel.add(receiverPortField);
        
        JButton testConnectionButton = new JButton("Test Connection");
        testConnectionButton.addActionListener(e -> testReceiverConnection());
        bottomPanel.add(testConnectionButton);
        
        add(topPanel, BorderLayout.NORTH);
        add(centerPanel, BorderLayout.CENTER);
        add(bottomPanel, BorderLayout.SOUTH);
    }
    
    private void browseVideo() {
        JFileChooser fileChooser = new JFileChooser();
        fileChooser.setDialogTitle("Select Video File");
        FileNameExtensionFilter filter = new FileNameExtensionFilter(
            "Video Files", "mp4", "avi", "mov", "mkv", "flv", "wmv");
        fileChooser.setFileFilter(filter);
        
        if (fileChooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            File selectedFile = fileChooser.getSelectedFile();
            currentVideoPath = selectedFile.getAbsolutePath();
            videoPathField.setText(currentVideoPath);
            startButton.setEnabled(true);
            statusLabel.setText("Video loaded: " + selectedFile.getName());
            logger.info("Video selected: {}", currentVideoPath);
        }
    }
    
    private void startProcessing() {
        if (currentVideoPath == null || currentVideoPath.isEmpty()) {
            JOptionPane.showMessageDialog(this, "Please select a video file first.", 
                                        "No Video", JOptionPane.WARNING_MESSAGE);
            return;
        }
        
        // Clear previous results
        tableModel.setRowCount(0);
        detectedEvents.clear();
        progressBar.setValue(0);
        
        // Update UI state
        startButton.setEnabled(false);
        pauseButton.setEnabled(true);
        cancelButton.setEnabled(true);
        browseButton.setEnabled(false);
        statusLabel.setText("Processing video...");
        
        // Initialize AlertSender if auto-send is enabled
        if (autoSendCheckBox.isSelected()) {
            String host = receiverHostField.getText();
            int port = Integer.parseInt(receiverPortField.getText());
            alertSender = new AlertSender(host, port);
        }
        
        // Build and submit processing task
        String detectionMode = (String) detectionModeCombo.getSelectedItem();
        int frameStep = (Integer) frameStepSpinner.getValue();
        
        VideoProcessingTask.Builder builder = new VideoProcessingTask.Builder()
            .videoPath(currentVideoPath)
            .detectionMode(detectionMode)
            .frameStep(frameStep)
            .callback(new ProcessingCallbackImpl());
        
        // Add model configuration if MODEL_BASED mode
        if ("MODEL_BASED".equals(detectionMode) || "BOTH".equals(detectionMode)) {
            if (modelPath != null && new File(modelPath).exists()) {
                builder.modelPath(modelPath)
                       .configPath(configPath)
                       .classNamesPath(classNamesPath);
            } else {
                JOptionPane.showMessageDialog(this,
                    "No AI model found in the models folder. Falling back to HEURISTIC detection.",
                    "Model Missing",
                    JOptionPane.WARNING_MESSAGE);
                detectionMode = "HEURISTIC";
                detectionModeCombo.setSelectedItem("HEURISTIC");
            }
        }

        builder.minContourArea(300.0)
               .iouThreshold(0.2)
               .velocityThreshold(10.0)
               .confidenceThreshold(0.35f);
        
        currentTask = builder.build();
        processingFuture = executorService.submit(currentTask);
        
        logger.info("Started video processing: mode={}, frameStep={}", detectionMode, frameStep);
    }
    
    private void togglePause() {
        if (currentTask != null) {
            if (currentTask.isPaused()) {
                currentTask.resume();
                pauseButton.setText("Pause");
                statusLabel.setText("Processing resumed...");
            } else {
                currentTask.pause();
                pauseButton.setText("Resume");
                statusLabel.setText("Processing paused");
            }
        }
    }
    
    private void cancelProcessing() {
        if (currentTask != null) {
            currentTask.cancel();
            statusLabel.setText("Processing cancelled");
            resetUIAfterProcessing();
        }
    }
    
    private void resetUIAfterProcessing() {
        startButton.setEnabled(true);
        pauseButton.setEnabled(false);
        pauseButton.setText("Pause");
        cancelButton.setEnabled(false);
        browseButton.setEnabled(true);
    }

    private void configureDefaultModelPaths() {
        File modelsDir = new File("models");
        if (!modelsDir.exists() || !modelsDir.isDirectory()) {
            return;
        }

        File classNames = new File(modelsDir, "coco.names");
        if (classNames.exists()) {
            classNamesPath = classNames.getAbsolutePath();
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
                modelPath = candidate.getAbsolutePath();
                return;
            }
        }

        File[] anyOnnx = modelsDir.listFiles((dir, name) -> name.toLowerCase().endsWith(".onnx"));
        if (anyOnnx != null && anyOnnx.length > 0) {
            modelPath = anyOnnx[0].getAbsolutePath();
        }
    }
    
    private void testReceiverConnection() {
        try {
            String host = receiverHostField.getText();
            int port = Integer.parseInt(receiverPortField.getText());
            
            AlertSender testSender = new AlertSender(host, port);
            boolean success = testSender.testConnection();
            testSender.shutdown();
            
            if (success) {
                JOptionPane.showMessageDialog(this, 
                    "Connection successful to " + host + ":" + port,
                    "Connection Test", JOptionPane.INFORMATION_MESSAGE);
            } else {
                JOptionPane.showMessageDialog(this, 
                    "Connection failed to " + host + ":" + port,
                    "Connection Test", JOptionPane.ERROR_MESSAGE);
            }
        } catch (NumberFormatException e) {
            JOptionPane.showMessageDialog(this, "Invalid port number", 
                                        "Error", JOptionPane.ERROR_MESSAGE);
        }
    }
    
    /**
     * Add detected event to the table.
     */
    private void addEventToTable(DetectedEvent event) {
        String eventId = event.getEventId();
        String time = event.getTimestamp().format(TIME_FORMATTER);
        String frames = event.getStartFrame() + " - " + event.getEndFrame();
        String confidence = String.format("%.2f%%", event.getConfidence() * 100);
        String method = event.getDetectionMethod();
        
        tableModel.addRow(new Object[]{eventId, time, frames, confidence, method, "Actions"});
        detectedEvents.add(event);
        
        // Auto-send if enabled
        if (autoSendCheckBox.isSelected() && alertSender != null) {
            sendEventToReceiver(event);
        }
    }
    
    /**
     * Send event to ReceiverApp as AccidentAlert.
     */
    private void sendEventToReceiver(DetectedEvent event) {
        AccidentAlert alert = convertToAccidentAlert(event);
        
        alertSender.sendAlert(alert, new AlertSender.SendCallback() {
            @Override
            public void onSuccess(AccidentAlert alert) {
                SwingUtilities.invokeLater(() -> {
                    event.setSentToReceiver(true);
                    statusLabel.setText("Alert sent: " + alert.getAlertId());
                    logger.info("Alert sent successfully: {}", alert.getAlertId());
                });
            }
            
            @Override
            public void onFailure(AccidentAlert alert, Exception e) {
                SwingUtilities.invokeLater(() -> {
                    statusLabel.setText("Failed to send alert: " + e.getMessage());
                    logger.error("Failed to send alert", e);
                });
            }
        });
    }
    
    /**
     * Convert DetectedEvent to AccidentAlert.
     */
    private AccidentAlert convertToAccidentAlert(DetectedEvent event) {
        AccidentAlert alert = new AccidentAlert();
        alert.setTimestamp(event.getTimestamp());
        alert.setImageData(event.getThumbnailImage());
        alert.setConfidence(event.getConfidence());
        alert.setDetectionMethod(event.getDetectionMethod());
        alert.setFrameNumber((event.getStartFrame() + event.getEndFrame()) / 2);
        alert.setStartFrame(event.getStartFrame());
        alert.setEndFrame(event.getEndFrame());
        alert.setVideoSource(event.getVideoPath());
        alert.setDescription("Video analysis detected collision");
        
        // Set dummy location (or derive from video metadata if available)
        alert.setLatitude(0.0);
        alert.setLongitude(0.0);
        alert.setLocation("Video Source");
        
        return alert;
    }
    
    /**
     * Processing callback implementation.
     */
    private class ProcessingCallbackImpl implements VideoProcessingTask.ProcessingCallback {
        @Override
        public void onProgress(int currentFrame, int totalFrames, Mat currentFrameMat) {
            SwingUtilities.invokeLater(() -> {
                int progress = (int) ((currentFrame / (double) totalFrames) * 100);
                progressBar.setValue(progress);
                statusLabel.setText(String.format("Processing: %d / %d frames (%d%%)", 
                                                 currentFrame, totalFrames, progress));
                
                // Update preview
                if (currentFrameMat != null && !currentFrameMat.empty()) {
                    BufferedImage image = VideoProcessingTask.matToBufferedImage(currentFrameMat);
                    ImageIcon icon = new ImageIcon(image.getScaledInstance(640, 480, Image.SCALE_FAST));
                    videoPreviewLabel.setIcon(icon);
                    videoPreviewLabel.setText(null);
                    currentFrameMat.release();
                }
            });
        }
        
        @Override
        public void onEventDetected(DetectedEvent event, Mat frameMat) {
            SwingUtilities.invokeLater(() -> {
                addEventToTable(event);
                logger.info("Event detected: {}", event.getEventId());
            });
            
            if (frameMat != null) {
                frameMat.release();
            }
        }
        
        @Override
        public void onError(Exception e) {
            SwingUtilities.invokeLater(() -> {
                statusLabel.setText("Error: " + e.getMessage());
                JOptionPane.showMessageDialog(VideoAnalyzerPanel.this, 
                    "Processing error: " + e.getMessage(), 
                    "Error", JOptionPane.ERROR_MESSAGE);
                resetUIAfterProcessing();
            });
        }
        
        @Override
        public void onComplete(List<DetectedEvent> allEvents) {
            SwingUtilities.invokeLater(() -> {
                progressBar.setValue(100);
                statusLabel.setText(String.format("Processing complete. %d events detected.", 
                                                 allEvents.size()));
                resetUIAfterProcessing();
                
                if (allEvents.isEmpty()) {
                    JOptionPane.showMessageDialog(VideoAnalyzerPanel.this, 
                        "No accident events detected in the video.", 
                        "Results", JOptionPane.INFORMATION_MESSAGE);
                }
            });
        }
    }
    
    /**
     * Button renderer for Actions column.
     */
    private class ButtonRenderer extends JPanel implements javax.swing.table.TableCellRenderer {
        private JButton downloadImageBtn;
        private JButton downloadClipBtn;
        private JButton sendBtn;
        
        public ButtonRenderer() {
            setLayout(new FlowLayout(FlowLayout.CENTER, 2, 2));
            downloadImageBtn = new JButton("Image");
            downloadClipBtn = new JButton("Clip");
            sendBtn = new JButton("Send");
            
            downloadImageBtn.setFont(new Font("Arial", Font.PLAIN, 10));
            downloadClipBtn.setFont(new Font("Arial", Font.PLAIN, 10));
            sendBtn.setFont(new Font("Arial", Font.PLAIN, 10));
            
            add(downloadImageBtn);
            add(downloadClipBtn);
            add(sendBtn);
        }
        
        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, 
                                                      boolean isSelected, boolean hasFocus, 
                                                      int row, int column) {
            return this;
        }
    }
    
    /**
     * Button editor for Actions column.
     */
    private class ButtonEditor extends DefaultCellEditor {
        private JPanel panel;
        private JButton downloadImageBtn;
        private JButton downloadClipBtn;
        private JButton sendBtn;
        private int currentRow;
        
        public ButtonEditor(JCheckBox checkBox) {
            super(checkBox);
            panel = new JPanel(new FlowLayout(FlowLayout.CENTER, 2, 2));
            
            downloadImageBtn = new JButton("Image");
            downloadClipBtn = new JButton("Clip");
            sendBtn = new JButton("Send");
            
            downloadImageBtn.setFont(new Font("Arial", Font.PLAIN, 10));
            downloadClipBtn.setFont(new Font("Arial", Font.PLAIN, 10));
            sendBtn.setFont(new Font("Arial", Font.PLAIN, 10));
            
            downloadImageBtn.addActionListener(e -> downloadImage());
            downloadClipBtn.addActionListener(e -> downloadClip());
            sendBtn.addActionListener(e -> sendAlert());
            
            panel.add(downloadImageBtn);
            panel.add(downloadClipBtn);
            panel.add(sendBtn);
        }
        
        @Override
        public Component getTableCellEditorComponent(JTable table, Object value, 
                                                    boolean isSelected, int row, int column) {
            this.currentRow = row;
            return panel;
        }
        
        private void downloadImage() {
            if (currentRow >= 0 && currentRow < detectedEvents.size()) {
                DetectedEvent event = detectedEvents.get(currentRow);
                String path = clipExporter.exportFrameImage(event, currentVideoPath, true);
                if (path != null) {
                    JOptionPane.showMessageDialog(VideoAnalyzerPanel.this, 
                        "Image saved to: " + path, "Export Success", JOptionPane.INFORMATION_MESSAGE);
                }
            }
            fireEditingStopped();
        }
        
        private void downloadClip() {
            if (currentRow >= 0 && currentRow < detectedEvents.size()) {
                DetectedEvent event = detectedEvents.get(currentRow);
                String path = clipExporter.exportVideoClip(event, currentVideoPath, 2, 2, true);
                if (path != null) {
                    JOptionPane.showMessageDialog(VideoAnalyzerPanel.this, 
                        "Clip saved to: " + path, "Export Success", JOptionPane.INFORMATION_MESSAGE);
                }
            }
            fireEditingStopped();
        }
        
        private void sendAlert() {
            if (currentRow >= 0 && currentRow < detectedEvents.size()) {
                DetectedEvent event = detectedEvents.get(currentRow);
                
                if (alertSender == null) {
                    String host = receiverHostField.getText();
                    int port = Integer.parseInt(receiverPortField.getText());
                    alertSender = new AlertSender(host, port);
                }
                
                sendEventToReceiver(event);
            }
            fireEditingStopped();
        }
    }
    
    // Configuration setters
    public void setModelPath(String modelPath) { this.modelPath = modelPath; }
    public void setConfigPath(String configPath) { this.configPath = configPath; }
    public void setClassNamesPath(String classNamesPath) { this.classNamesPath = classNamesPath; }
    public void setOutputDirectory(String outputDirectory) { 
        this.outputDirectory = outputDirectory; 
        this.clipExporter = new ClipExporter(outputDirectory);
    }
    
    /**
     * Cleanup resources when panel is closed.
     */
    public void cleanup() {
        if (currentTask != null) {
            currentTask.cancel();
        }
        if (executorService != null) {
            executorService.shutdown();
        }
        if (alertSender != null) {
            alertSender.shutdown();
        }
    }
}
