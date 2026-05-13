package com.smartcity.ui;

import com.smartcity.model.AccidentAlert;
import com.smartcity.network.AlertReceiver;
import org.opencv.core.Core;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.border.TitledBorder;
import java.awt.*;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.time.format.DateTimeFormatter;

/**
 * Main ReceiverApp with integrated Video Analyzer tab.
 * This is the main application window that:
 * - Receives real-time accident alerts on TCP port
 * - Displays received alerts with image and location
 * - Provides Video Analyzer tab for batch processing
 */
public class ReceiverApp extends JFrame {
    private static final Logger logger = LoggerFactory.getLogger(ReceiverApp.class);
    private static final DateTimeFormatter TIME_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    
    private JTabbedPane tabbedPane;
    private JPanel receiverPanel;
    private RealTimeDetectorPanel realTimeDetectorPanel;
    private VideoAnalyzerPanel videoAnalyzerPanel;
    private AlertReceiver alertReceiver;
    
    // Receiver UI components
    private JLabel statusLabel;
    private JLabel imageLabel;
    private JTextArea alertDetailsArea;
    private JTextArea alertHistoryArea;
    private JButton openLocationButton;
    
    private int serverPort = 9090;
    
    public ReceiverApp() {
        super("Smart City Monitoring - Emergency Alert Receiver");
        initializeOpenCV();
        initComponents();
        layoutComponents();
        startAlertReceiver();
        
        setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                shutdown();
            }
        });
        
        setSize(1200, 800);
        setLocationRelativeTo(null);
    }
    
    private void initializeOpenCV() {
        try {
            System.loadLibrary(Core.NATIVE_LIBRARY_NAME);
            logger.info("OpenCV library loaded successfully");
        } catch (UnsatisfiedLinkError e) {
            try {
                // Fallback: Try to load from specific path for this project
                String opencvPath = "E:\\JAVAPROJECT\\opencv\\build\\java\\x64\\opencv_java4120.dll";
                System.load(opencvPath);
                logger.info("OpenCV library loaded successfully from absolute path: " + opencvPath);
            } catch (UnsatisfiedLinkError | Exception ex) {
                logger.error("Failed to load OpenCV library", ex);
                JOptionPane.showMessageDialog(this, 
                    "Failed to load OpenCV library. Video analysis features will not work.\n" +
                    "Please ensure opencv_java4xx.dll is in your PATH or java.library.path.",
                    "OpenCV Error", JOptionPane.ERROR_MESSAGE);
            }
        }
    }
    
    private void initComponents() {
        tabbedPane = new JTabbedPane();
        
        // Initialize Receiver Panel
        receiverPanel = createReceiverPanel();
        
        // Initialize Real-time Camera Panel
        realTimeDetectorPanel = new RealTimeDetectorPanel();

        // Initialize Video Analyzer Panel (upload and batch detection)
        videoAnalyzerPanel = new VideoAnalyzerPanel();
        
        // Add tabs
        tabbedPane.addTab("Emergency Alert Receiver", receiverPanel);
        tabbedPane.addTab("Real-time Camera", realTimeDetectorPanel);
        tabbedPane.addTab("Video Analyzer", videoAnalyzerPanel);
    }
    
    private JPanel createReceiverPanel() {
        JPanel panel = new JPanel(new BorderLayout(10, 10));
        panel.setBorder(new EmptyBorder(10, 10, 10, 10));
        
        // Header with status
        JPanel headerPanel = new JPanel(new BorderLayout());
        headerPanel.setBackground(new Color(220, 53, 69));
        headerPanel.setBorder(new EmptyBorder(15, 15, 15, 15));
        
        JLabel titleLabel = new JLabel("Emergency Alert Receiver");
        titleLabel.setFont(new Font("Arial", Font.BOLD, 24));
        titleLabel.setForeground(Color.WHITE);
        
        statusLabel = new JLabel("Status: Server started on port " + serverPort);
        statusLabel.setFont(new Font("Arial", Font.PLAIN, 14));
        statusLabel.setForeground(Color.WHITE);
        
        headerPanel.add(titleLabel, BorderLayout.WEST);
        headerPanel.add(statusLabel, BorderLayout.EAST);
        
        // Center panel with image and details
        JPanel centerPanel = new JPanel(new GridLayout(1, 2, 10, 0));
        
        // Image panel
        JPanel imagePanel = new JPanel(new BorderLayout());
        imagePanel.setBorder(new TitledBorder("Accident Image"));
        
        imageLabel = new JLabel("No accident image");
        imageLabel.setHorizontalAlignment(JLabel.CENTER);
        imageLabel.setPreferredSize(new Dimension(480, 360));
        imageLabel.setBorder(BorderFactory.createLineBorder(Color.GRAY));
        imagePanel.add(new JScrollPane(imageLabel), BorderLayout.CENTER);
        
        // Alert details panel
        JPanel detailsPanel = new JPanel(new BorderLayout());
        detailsPanel.setBorder(new TitledBorder("Alert Details"));
        
        alertDetailsArea = new JTextArea("No alerts received yet.\n\nWaiting for accident detection...");
        alertDetailsArea.setEditable(false);
        alertDetailsArea.setFont(new Font("Monospaced", Font.PLAIN, 12));
        detailsPanel.add(new JScrollPane(alertDetailsArea), BorderLayout.CENTER);
        
        // Location panel
        JPanel locationPanel = new JPanel(new BorderLayout());
        locationPanel.setBorder(new TitledBorder("Accident Location"));
        
        openLocationButton = new JButton("View Location");
        openLocationButton.setEnabled(true);
        openLocationButton.addActionListener(e -> openLocation());
        
        JLabel locationPlaceholder = new JLabel("Map preview unavailable", JLabel.CENTER);
        locationPlaceholder.setPreferredSize(new Dimension(400, 200));
        locationPlaceholder.setBorder(BorderFactory.createLineBorder(Color.GRAY));
        
        locationPanel.add(locationPlaceholder, BorderLayout.CENTER);
        locationPanel.add(openLocationButton, BorderLayout.SOUTH);
        
        JPanel rightPanel = new JPanel(new BorderLayout(0, 10));
        rightPanel.add(detailsPanel, BorderLayout.CENTER);
        rightPanel.add(locationPanel, BorderLayout.SOUTH);
        
        centerPanel.add(imagePanel);
        centerPanel.add(rightPanel);
        
        // Alert history
        JPanel historyPanel = new JPanel(new BorderLayout());
        historyPanel.setBorder(new TitledBorder("Alert History"));
        
        alertHistoryArea = new JTextArea(5, 50);
        alertHistoryArea.setEditable(false);
        alertHistoryArea.setFont(new Font("Monospaced", Font.PLAIN, 11));
        historyPanel.add(new JScrollPane(alertHistoryArea), BorderLayout.CENTER);
        
        panel.add(headerPanel, BorderLayout.NORTH);
        panel.add(centerPanel, BorderLayout.CENTER);
        panel.add(historyPanel, BorderLayout.SOUTH);
        
        return panel;
    }
    
    private void layoutComponents() {
        setLayout(new BorderLayout());
        add(tabbedPane, BorderLayout.CENTER);
    }
    
    private void startAlertReceiver() {
        alertReceiver = new AlertReceiver(serverPort, this::handleReceivedAlert);
        alertReceiver.start();
        logger.info("Alert receiver started on port {}", serverPort);
    }
    
    /**
     * Handle received AccidentAlert from TCP.
     */
    private void handleReceivedAlert(AccidentAlert alert) {
        SwingUtilities.invokeLater(() -> {
            displayAlert(alert);
            addToHistory(alert);
            logger.info("Received alert: {}", alert.getAlertId());
        });
    }
    
    private void displayAlert(AccidentAlert alert) {
        // Update status
        statusLabel.setText("Status: Alert received at " + alert.getTimestamp().format(TIME_FORMATTER));
        
        // Show popup notification
        String message = String.format(
            "Accident Alert Received!\n\n" +
            "Alert ID: %s\n" +
            "Time: %s\n" +
            "Confidence: %.2f%%\n" +
            "Location: %.6f, %.6f",
            alert.getAlertId().substring(0, 8) + "...",
            alert.getTimestamp().format(TIME_FORMATTER),
            alert.getConfidence() * 100,
            alert.getLatitude(),
            alert.getLongitude()
        );
        JOptionPane.showMessageDialog(this,
            message,
            "Accident Alert",
            JOptionPane.WARNING_MESSAGE);
        
        // Display image
        if (alert.getImageData() != null && alert.getImageData().length > 0) {
            try {
                ImageIcon icon = new ImageIcon(alert.getImageData());
                Image scaledImage = icon.getImage().getScaledInstance(480, 360, Image.SCALE_SMOOTH);
                imageLabel.setIcon(new ImageIcon(scaledImage));
                imageLabel.setText(null);
            } catch (Exception e) {
                logger.error("Failed to display image", e);
                imageLabel.setText("Failed to load image");
            }
        }
        
        // Display details
        StringBuilder details = new StringBuilder();
        details.append("Alert ID: ").append(alert.getAlertId()).append("\n");
        details.append("Timestamp: ").append(alert.getTimestamp().format(TIME_FORMATTER)).append("\n");
        details.append("Confidence: ").append(String.format("%.2f%%", alert.getConfidence() * 100)).append("\n");
        details.append("Detection Method: ").append(alert.getDetectionMethod()).append("\n");
        
        if (alert.getVideoSource() != null) {
            details.append("Video Source: ").append(alert.getVideoSource()).append("\n");
            details.append("Frame Range: ").append(alert.getStartFrame())
                   .append(" - ").append(alert.getEndFrame()).append("\n");
        }
        
        details.append("\nLocation: ");
        if (alert.getLocation() != null && !alert.getLocation().isEmpty()) {
            details.append(alert.getLocation()).append("\n");
        } else {
            details.append("Video Source\n");
        }
        details.append("Coordinates: (").append(alert.getLatitude())
               .append(", ").append(alert.getLongitude()).append(")\n");
        
        if (alert.getDescription() != null) {
            details.append("\nDescription: ").append(alert.getDescription());
        }
        
        alertDetailsArea.setText(details.toString());
    }
    
    private void addToHistory(AccidentAlert alert) {
        String historyEntry = String.format("[%s] %s - Confidence: %.2f%% - Method: %s\n",
            alert.getTimestamp().format(TIME_FORMATTER),
            alert.getAlertId(),
            alert.getConfidence() * 100,
            alert.getDetectionMethod());
        
        alertHistoryArea.append(historyEntry);
        alertHistoryArea.setCaretPosition(alertHistoryArea.getDocument().getLength());
    }
    
    private void openLocation() {
        // Open default location in Chrome (Google Maps)
        double lat = 11.055438024445147;
        double lon = 78.04850623254687;
        String url = String.format("https://www.google.com/maps?q=%.10f,%.10f", lat, lon);
        
        try {
            // Try to open Chrome specifically
            String chromePath = "C:\\Program Files\\Google\\Chrome\\Application\\chrome.exe";
            ProcessBuilder pb = new ProcessBuilder(chromePath, url);
            pb.start();
            logger.info("Opened location in Chrome: {}, {}", lat, lon);
        } catch (Exception e) {
            logger.error("Failed to open Chrome, trying default browser", e);
            try {
                // Fallback to default browser
                if (Desktop.isDesktopSupported()) {
                    Desktop.getDesktop().browse(new java.net.URI(url));
                }
            } catch (Exception ex) {
                logger.error("Failed to open location in browser", ex);
                JOptionPane.showMessageDialog(this,
                    "Could not open browser. Please visit: " + url,
                    "Error", JOptionPane.ERROR_MESSAGE);
            }
        }
    }
    
    private void shutdown() {
        int confirm = JOptionPane.showConfirmDialog(this,
            "Are you sure you want to exit?", "Confirm Exit",
            JOptionPane.YES_NO_OPTION);
        
        if (confirm == JOptionPane.YES_OPTION) {
            logger.info("Shutting down application...");
            
            if (alertReceiver != null) {
                alertReceiver.stop();
            }
            
            if (realTimeDetectorPanel != null) {
                realTimeDetectorPanel.cleanup();
            }

            if (videoAnalyzerPanel != null) {
                videoAnalyzerPanel.cleanup();
            }
            
            dispose();
            System.exit(0);
        }
    }
    
    public static void main(String[] args) {
        // Set look and feel
        try {
            UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
        } catch (Exception e) {
            logger.warn("Failed to set system look and feel", e);
        }
        
        SwingUtilities.invokeLater(() -> {
            ReceiverApp app = new ReceiverApp();
            app.setVisible(true);
            logger.info("ReceiverApp started successfully");
        });
    }
}
