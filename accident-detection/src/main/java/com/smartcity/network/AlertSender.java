package com.smartcity.network;

import com.smartcity.model.AccidentAlert;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.*;
import java.net.Socket;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * AlertSender handles TCP transmission of AccidentAlert objects to the ReceiverApp.
 * Thread-safe implementation using ExecutorService.
 */
public class AlertSender {
    private static final Logger logger = LoggerFactory.getLogger(AlertSender.class);
    
    private final String host;
    private final int port;
    private final ExecutorService executorService;
    
    public AlertSender(String host, int port) {
        this.host = host;
        this.port = port;
        this.executorService = Executors.newSingleThreadExecutor();
    }
    
    /**
     * Send AccidentAlert asynchronously to the receiver server.
     * 
     * @param alert The AccidentAlert to send
     * @param callback Callback to notify success/failure
     */
    public void sendAlert(AccidentAlert alert, SendCallback callback) {
        executorService.submit(() -> {
            try {
                sendAlertSync(alert);
                if (callback != null) {
                    callback.onSuccess(alert);
                }
                logger.info("Successfully sent alert: {}", alert.getAlertId());
            } catch (Exception e) {
                if (callback != null) {
                    callback.onFailure(alert, e);
                }
                logger.error("Failed to send alert: {}", alert.getAlertId(), e);
            }
        });
    }
    
    /**
     * Send alert synchronously (blocking call).
     */
    private void sendAlertSync(AccidentAlert alert) throws IOException {
        try (Socket socket = new Socket(host, port);
             ObjectOutputStream oos = new ObjectOutputStream(socket.getOutputStream())) {
            
            oos.writeObject(alert);
            oos.flush();
            
            logger.debug("Alert sent to {}:{} - {}", host, port, alert.getAlertId());
        }
    }
    
    /**
     * Shutdown the executor service gracefully.
     */
    public void shutdown() {
        executorService.shutdown();
        logger.info("AlertSender shutdown");
    }
    
    /**
     * Callback interface for alert sending operations.
     */
    public interface SendCallback {
        void onSuccess(AccidentAlert alert);
        void onFailure(AccidentAlert alert, Exception e);
    }
    
    /**
     * Test connection to the receiver server.
     */
    public boolean testConnection() {
        try (Socket socket = new Socket(host, port)) {
            logger.info("Connection test successful to {}:{}", host, port);
            return true;
        } catch (IOException e) {
            logger.warn("Connection test failed to {}:{}", host, port, e);
            return false;
        }
    }
}
