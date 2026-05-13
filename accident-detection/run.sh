#!/bin/bash
# Accident Detection System - Linux/Mac Launcher

echo "=================================================="
echo "  Smart City Accident Detection System"
echo "  Starting ReceiverApp with Video Analyzer..."
echo "=================================================="
echo ""

# Configuration
OPENCV_PATH="/usr/local/lib"  # Adjust for your OpenCV installation
JAR_FILE="target/accident-detection-1.0.0-jar-with-dependencies.jar"

# Check if OpenCV library exists
if [ ! -f "$OPENCV_PATH/libopencv_java*.so" ] && [ ! -f "$OPENCV_PATH/libopencv_java*.dylib" ]; then
    echo "[ERROR] OpenCV library not found in: $OPENCV_PATH"
    echo "Please update OPENCV_PATH in this script"
    exit 1
fi

echo "[OK] Found OpenCV library in: $OPENCV_PATH"

# Check if JAR exists
if [ ! -f "$JAR_FILE" ]; then
    echo "[ERROR] JAR file not found: $JAR_FILE"
    echo "Please run 'mvn clean package' first"
    exit 1
fi

echo "[OK] Found application JAR: $JAR_FILE"

# Create logs directory
mkdir -p logs

# Set library path and run
echo ""
echo "Starting application..."

# For Linux
export LD_LIBRARY_PATH="$OPENCV_PATH:$LD_LIBRARY_PATH"

# For macOS (uncomment if on Mac)
# export DYLD_LIBRARY_PATH="$OPENCV_PATH:$DYLD_LIBRARY_PATH"

java -Djava.library.path="$OPENCV_PATH" -jar $JAR_FILE

echo ""
echo "Application closed."
