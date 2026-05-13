package com.smartcity.network;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.smartcity.model.RealTimeAccidentAlert;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.*;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * JSON-based AlertSender for real-time accident alerts.
 * Sends RealTimeAccidentAlert objects as JSON over TCP with retry logic.
 */
public class JsonAlertSender {
    private static final Logger logger = LoggerFactory.getLogger(JsonAlertSender.class);
    
    private final String host;
    private final int port;
    private final ExecutorService executor;
    private final Gson gson;
    
    // Retry configuration
    private int maxRetries = 3;
    private long retryDelayMs = 1000; // Initial delay
    private double backoffMultiplier = 2.0;
    
    public JsonAlertSender(String host, int port) {
        this.host = host;
        this.port = port;
        this.executor = Executors.newCachedThreadPool();
        this.gson = new GsonBuilder()
                .setPrettyPrinting()
                .create();
    }
    
    /**
     * Send alert asynchronously with callback.
     */
    public void sendAlertAsync(RealTimeAccidentAlert alert, SendCallback callback) {
        executor.submit(() -> {
            try {
                boolean success = sendAlertSync(alert);
                if (callback != null) {
                    if (success) {
                        callback.onSuccess(alert);
                    } else {
                        callback.onFailure(alert, new Exception("Failed after " + maxRetries + " retries"));
                    }
                }
            } catch (Exception e) {
                logger.error("Error sending alert asynchronously", e);
                if (callback != null) {
                    callback.onFailure(alert, e);
                }
            }
        });
    }
    
    /**
     * Send alert synchronously with retry and exponential backoff.
     * 
     * @param alert The alert to send
     * @return true if sent successfully, false otherwise
     */
    public boolean sendAlertSync(RealTimeAccidentAlert alert) {
        int attempt = 0;
        long currentDelay = retryDelayMs;
        
        while (attempt < maxRetries) {
            try {
                attempt++;
                logger.debug("Sending alert (attempt {}/{}): {}", attempt, maxRetries, alert.getAlertId());
                
                // Convert alert to JSON
                String json = gson.toJson(alert);
                byte[] jsonBytes = json.getBytes(StandardCharsets.UTF_8);
                
                // Send over TCP
                try (Socket socket = new Socket(host, port);
                     OutputStream os = socket.getOutputStream();
                     DataOutputStream dos = new DataOutputStream(os)) {
                    
                    // Send length-prefixed JSON
                    dos.writeInt(jsonBytes.length);
                    dos.write(jsonBytes);
                    dos.flush();
                    
                    logger.info("Alert sent successfully: {} ({} bytes)", alert.getAlertId(), jsonBytes.length);
                    return true;
                }
                
            } catch (IOException e) {
                logger.warn("Failed to send alert (attempt {}/{}): {}", attempt, maxRetries, e.getMessage());
                
                if (attempt < maxRetries) {
                    try {
                        Thread.sleep(currentDelay);
                        currentDelay = (long) (currentDelay * backoffMultiplier);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        return false;
                    }
                }
            }
        }
        
        logger.error("Failed to send alert after {} attempts: {}", maxRetries, alert.getAlertId());
        return false;
    }
    
    /**
     * Test connection to receiver.
     */
    public boolean testConnection() {
        try (Socket socket = new Socket(host, port)) {
            logger.info("Connection test successful to {}:{}", host, port);
            return true;
        } catch (IOException e) {
            logger.warn("Connection test failed to {}:{}: {}", host, port, e.getMessage());
            return false;
        }
    }
    
    /**
     * Shutdown executor service.
     */
    public void shutdown() {
        executor.shutdown();
    }
    
    // Configuration setters
    public void setMaxRetries(int maxRetries) {
        this.maxRetries = maxRetries;
    }
    
    public void setRetryDelayMs(long retryDelayMs) {
        this.retryDelayMs = retryDelayMs;
    }
    
    public void setBackoffMultiplier(double backoffMultiplier) {
        this.backoffMultiplier = backoffMultiplier;
    }
    
    /**
     * Callback interface for async send operations.
     */
    public interface SendCallback {
        void onSuccess(RealTimeAccidentAlert alert);
        void onFailure(RealTimeAccidentAlert alert, Exception error);
    }
}
