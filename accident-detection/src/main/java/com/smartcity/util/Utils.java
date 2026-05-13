package com.smartcity.util;

import org.opencv.core.Mat;
import org.opencv.core.MatOfByte;
import org.opencv.imgcodecs.Imgcodecs;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferByte;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.Instant;
import java.util.Base64;

/**
 * Utility class for common operations in accident detection system.
 * Provides image conversion, Base64 encoding, and timestamp utilities.
 */
public class Utils {
    private static final Logger logger = LoggerFactory.getLogger(Utils.class);
    
    /**
     * Convert OpenCV Mat to BufferedImage for Swing display.
     * 
     * @param mat OpenCV Mat (should be BGR or GRAY)
     * @return BufferedImage ready for Swing JLabel
     */
    public static BufferedImage matToBufferedImage(Mat mat) {
        if (mat == null || mat.empty()) {
            return null;
        }
        
        int type = BufferedImage.TYPE_BYTE_GRAY;
        if (mat.channels() > 1) {
            type = BufferedImage.TYPE_3BYTE_BGR;
        }
        
        int bufferSize = mat.channels() * mat.cols() * mat.rows();
        byte[] buffer = new byte[bufferSize];
        mat.get(0, 0, buffer);
        
        BufferedImage image = new BufferedImage(mat.cols(), mat.rows(), type);
        final byte[] targetPixels = ((DataBufferByte) image.getRaster().getDataBuffer()).getData();
        System.arraycopy(buffer, 0, targetPixels, 0, buffer.length);
        
        return image;
    }
    
    /**
     * Convert OpenCV Mat to JPG byte array.
     * 
     * @param mat OpenCV Mat
     * @return JPG encoded bytes
     */
    public static byte[] matToJpgBytes(Mat mat) {
        if (mat == null || mat.empty()) {
            return new byte[0];
        }
        
        MatOfByte buffer = new MatOfByte();
        Imgcodecs.imencode(".jpg", mat, buffer);
        return buffer.toArray();
    }
    
    /**
     * Convert BufferedImage to JPG byte array.
     * 
     * @param image BufferedImage
     * @return JPG encoded bytes
     */
    public static byte[] bufferedImageToJpgBytes(BufferedImage image) {
        if (image == null) {
            return new byte[0];
        }
        
        try (ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
            ImageIO.write(image, "jpg", baos);
            return baos.toByteArray();
        } catch (IOException e) {
            logger.error("Failed to convert BufferedImage to JPG bytes", e);
            return new byte[0];
        }
    }
    
    /**
     * Encode byte array to Base64 string.
     * 
     * @param bytes Raw bytes (e.g., JPG image data)
     * @return Base64 encoded string
     */
    public static String encodeBase64(byte[] bytes) {
        if (bytes == null || bytes.length == 0) {
            return "";
        }
        return Base64.getEncoder().encodeToString(bytes);
    }
    
    /**
     * Decode Base64 string to byte array.
     * 
     * @param base64 Base64 encoded string
     * @return Decoded bytes
     */
    public static byte[] decodeBase64(String base64) {
        if (base64 == null || base64.isEmpty()) {
            return new byte[0];
        }
        return Base64.getDecoder().decode(base64);
    }
    
    /**
     * Get current timestamp in milliseconds since epoch.
     * 
     * @return Current timestamp (milliseconds)
     */
    public static long getCurrentTimestamp() {
        return Instant.now().toEpochMilli();
    }
    
    /**
     * Format timestamp to human-readable string.
     * 
     * @param timestampMs Timestamp in milliseconds
     * @return Formatted string (ISO-8601)
     */
    public static String formatTimestamp(long timestampMs) {
        return Instant.ofEpochMilli(timestampMs).toString();
    }
    
    /**
     * Clamp value between min and max.
     * 
     * @param value Value to clamp
     * @param min Minimum value
     * @param max Maximum value
     * @return Clamped value
     */
    public static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
    
    /**
     * Clamp value between min and max (float version).
     * 
     * @param value Value to clamp
     * @param min Minimum value
     * @param max Maximum value
     * @return Clamped value
     */
    public static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }
    
    /**
     * Clamp value between min and max (double version).
     * 
     * @param value Value to clamp
     * @param min Minimum value
     * @param max Maximum value
     * @return Clamped value
     */
    public static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }
}
