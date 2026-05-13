package com.smartcity.network;

import com.smartcity.model.AccidentAlert;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests for AlertSender and AlertReceiver.
 */
public class AlertNetworkTest {
    
    private static final int TEST_PORT = 9999;
    private AlertReceiver receiver;
    private AlertSender sender;
    
    @BeforeEach
    public void setUp() {
        sender = new AlertSender("localhost", TEST_PORT);
    }
    
    @AfterEach
    public void tearDown() {
        if (receiver != null) {
            receiver.stop();
        }
        if (sender != null) {
            sender.shutdown();
        }
    }
    
    @Test
    public void testAlertSendReceive() throws Exception {
        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<AccidentAlert> receivedAlert = new AtomicReference<>();
        
        // Start receiver
        receiver = new AlertReceiver(TEST_PORT, alert -> {
            receivedAlert.set(alert);
            latch.countDown();
        });
        receiver.start();
        
        // Wait for server to start
        Thread.sleep(500);
        
        // Create and send alert
        AccidentAlert sentAlert = new AccidentAlert();
        sentAlert.setTimestamp(LocalDateTime.now());
        sentAlert.setConfidence(0.85);
        sentAlert.setDetectionMethod("HEURISTIC");
        sentAlert.setLatitude(40.7128);
        sentAlert.setLongitude(-74.0060);
        sentAlert.setImageData(new byte[]{1, 2, 3, 4, 5});
        
        sender.sendAlert(sentAlert, null);
        
        // Wait for alert to be received
        boolean received = latch.await(5, TimeUnit.SECONDS);
        assertTrue(received, "Alert should be received within timeout");
        
        AccidentAlert alert = receivedAlert.get();
        assertNotNull(alert, "Received alert should not be null");
        assertEquals(sentAlert.getAlertId(), alert.getAlertId(), "Alert IDs should match");
        assertEquals(sentAlert.getConfidence(), alert.getConfidence(), 0.001);
        assertEquals(sentAlert.getDetectionMethod(), alert.getDetectionMethod());
    }
    
    @Test
    public void testConnectionTest() {
        // Start receiver
        receiver = new AlertReceiver(TEST_PORT, alert -> {});
        receiver.start();
        
        try {
            Thread.sleep(500); // Wait for server to start
            boolean connected = sender.testConnection();
            assertTrue(connected, "Connection test should succeed");
        } catch (InterruptedException e) {
            fail("Test interrupted");
        }
    }
    
    @Test
    public void testSendWithCallback() throws Exception {
        CountDownLatch successLatch = new CountDownLatch(1);
        AtomicReference<AccidentAlert> callbackAlert = new AtomicReference<>();
        
        // Start receiver
        receiver = new AlertReceiver(TEST_PORT, alert -> {});
        receiver.start();
        Thread.sleep(500);
        
        // Send with callback
        AccidentAlert alert = new AccidentAlert();
        alert.setConfidence(0.9);
        
        sender.sendAlert(alert, new AlertSender.SendCallback() {
            @Override
            public void onSuccess(AccidentAlert alert) {
                callbackAlert.set(alert);
                successLatch.countDown();
            }
            
            @Override
            public void onFailure(AccidentAlert alert, Exception e) {
                fail("Send should not fail");
            }
        });
        
        boolean success = successLatch.await(5, TimeUnit.SECONDS);
        assertTrue(success, "Callback should be called");
        assertNotNull(callbackAlert.get());
    }
    
    @Test
    public void testMultipleAlerts() throws Exception {
        CountDownLatch latch = new CountDownLatch(3);
        
        receiver = new AlertReceiver(TEST_PORT, alert -> latch.countDown());
        receiver.start();
        Thread.sleep(500);
        
        // Send multiple alerts
        for (int i = 0; i < 3; i++) {
            AccidentAlert alert = new AccidentAlert();
            alert.setConfidence(0.7 + i * 0.1);
            sender.sendAlert(alert, null);
            Thread.sleep(100); // Small delay between sends
        }
        
        boolean allReceived = latch.await(10, TimeUnit.SECONDS);
        assertTrue(allReceived, "All alerts should be received");
    }
}
