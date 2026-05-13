package com.smartcity.network;

import com.google.gson.Gson;
import com.smartcity.model.AccidentAlert;
import com.smartcity.model.RealTimeAccidentAlert;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.*;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Base64;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * AlertReceiver listens for incoming AccidentAlert objects on a TCP port.
 * Runs on a separate thread and notifies callback when alerts are received.
 */
public class AlertReceiver {
    private static final Logger logger = LoggerFactory.getLogger(AlertReceiver.class);
    
    private final int port;
    private final Consumer<AccidentAlert> alertCallback;
    private final ExecutorService executorService;
    private ServerSocket serverSocket;
    private volatile boolean running = false;
    
    public AlertReceiver(int port, Consumer<AccidentAlert> alertCallback) {
        this.port = port;
        this.alertCallback = alertCallback;
        this.executorService = Executors.newCachedThreadPool();
    }
    
    /**
     * Start the alert receiver server.
     */
    public void start() {
        if (running) {
            logger.warn("Alert receiver already running");
            return;
        }
        
        executorService.submit(() -> {
            try {
                serverSocket = new ServerSocket(port);
                running = true;
                logger.info("Alert receiver started on port {}", port);
                
                while (running) {
                    try {
                        Socket clientSocket = serverSocket.accept();
                        logger.debug("Client connected from {}", clientSocket.getRemoteSocketAddress());
                        
                        // Handle client in separate thread
                        executorService.submit(() -> handleClient(clientSocket));
                    } catch (IOException e) {
                        if (running) {
                            logger.error("Error accepting client connection", e);
                        }
                    }
                }
            } catch (IOException e) {
                logger.error("Failed to start alert receiver on port {}", port, e);
            }
        });
    }
    
    /**
     * Handle incoming client connection.
     * Supports both JSON (from RealTimeDetectorPanel) and Object serialization.
     */
    private void handleClient(Socket clientSocket) {
        try {
            InputStream inputStream = clientSocket.getInputStream();
            PushbackInputStream pushback = new PushbackInputStream(inputStream, 4);

            int b1 = pushback.read();
            int b2 = pushback.read();
            if (b1 == -1 || b2 == -1) {
                return;
            }

            pushback.unread(new byte[]{(byte) b1, (byte) b2});

            boolean isJavaStream = (b1 == 0xAC && b2 == 0xED);
            if (isJavaStream) {
                ObjectInputStream ois = new ObjectInputStream(pushback);
                AccidentAlert alert = (AccidentAlert) ois.readObject();

                if (alert != null) {
                    logger.info("Received serialized alert: {}", alert.getAlertId());

                    if (alertCallback != null) {
                        alertCallback.accept(alert);
                    }
                }
            } else {
                DataInputStream dis = new DataInputStream(pushback);

                int length = dis.readInt();
                if (length <= 0 || length > 10_000_000) {
                    throw new IOException("Invalid JSON length: " + length);
                }

                byte[] jsonBytes = new byte[length];
                dis.readFully(jsonBytes);

                String jsonData = new String(jsonBytes, StandardCharsets.UTF_8);
                Gson gson = new Gson();
                RealTimeAccidentAlert realTimeAlert = gson.fromJson(jsonData, RealTimeAccidentAlert.class);

                AccidentAlert alert = convertToAccidentAlert(realTimeAlert);
                if (alert != null) {
                    logger.info("Received JSON alert: {}", alert.getAlertId());

                    if (alertCallback != null) {
                        alertCallback.accept(alert);
                    }
                }
            }
        } catch (Exception e) {
            logger.error("Error handling client", e);
        } finally {
            try {
                clientSocket.close();
            } catch (IOException e) {
                logger.error("Error closing client socket", e);
            }
        }
    }
    
    /**
     * Convert RealTimeAccidentAlert to AccidentAlert for display.
     */
    private AccidentAlert convertToAccidentAlert(RealTimeAccidentAlert realTimeAlert) {
        AccidentAlert alert = new AccidentAlert();
        alert.setAlertId(realTimeAlert.getAlertId());
        
        // Convert timestamp
        LocalDateTime timestamp = LocalDateTime.ofInstant(
            Instant.ofEpochMilli(realTimeAlert.getEventStartTimestamp()),
            ZoneId.systemDefault()
        );
        alert.setTimestamp(timestamp);
        
        // Convert image
        if (realTimeAlert.getTopImageBase64() != null) {
            byte[] imageBytes = Base64.getDecoder().decode(realTimeAlert.getTopImageBase64());
            alert.setImageData(imageBytes);
        }
        
        // Set detection details
        alert.setConfidence(realTimeAlert.getObjects().isEmpty() ? 0.5 : 
                          realTimeAlert.getObjects().get(0).getConfidence());
        alert.setDetectionMethod(realTimeAlert.getMeta().getDetectionMode());
        
        // Set video source information
        if ("video_file".equals(realTimeAlert.getMeta().getSourceType())) {
            String videoFileName = realTimeAlert.getMeta().getVideoFileName();
            alert.setVideoSource(videoFileName != null ? videoFileName : "Unknown Video");
            alert.setLocation("Video File: " + (videoFileName != null ? videoFileName : "Unknown"));
            alert.setDescription("Collision detected in video file at frame " + realTimeAlert.getFrameIndex());
        } else {
            alert.setVideoSource("Camera " + realTimeAlert.getCameraId());
            alert.setLocation("Camera " + realTimeAlert.getCameraId());
            alert.setDescription("Real-time collision detected at frame " + realTimeAlert.getFrameIndex());
        }
        
        alert.setStartFrame(realTimeAlert.getFrameIndex());
        alert.setEndFrame(realTimeAlert.getFrameIndex());
        
        return alert;
    }
    
    /**
     * Stop the alert receiver server.
     */
    public void stop() {
        running = false;
        
        if (serverSocket != null && !serverSocket.isClosed()) {
            try {
                serverSocket.close();
            } catch (IOException e) {
                logger.error("Error closing server socket", e);
            }
        }
        
        executorService.shutdown();
        logger.info("Alert receiver stopped");
    }
    
    public boolean isRunning() {
        return running;
    }
}
