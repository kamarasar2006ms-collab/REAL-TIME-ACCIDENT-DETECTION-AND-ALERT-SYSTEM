# Accident Detection System - Windows Launcher
# Run this script to start the application with proper OpenCV library path

Write-Host "==================================================" -ForegroundColor Cyan
Write-Host "  Smart City Accident Detection System" -ForegroundColor Cyan
Write-Host "  Starting ReceiverApp with Video Analyzer..." -ForegroundColor Cyan
Write-Host "==================================================" -ForegroundColor Cyan
Write-Host ""

# Configuration
$OPENCV_PATH = "E:\JAVAPROJECT\opencv\build\java\x64"
$OPENCV_JAR = "E:\JAVAPROJECT\opencv\build\java\opencv-4120.jar"
$JAR_FILE = "target\accident-detection-1.0.0-jar-with-dependencies.jar"
$MAIN_CLASS = "com.smartcity.ui.ReceiverApp"

# Check if OpenCV DLL exists
if (Test-Path "$OPENCV_PATH\opencv_java*.dll") {
    Write-Host "[OK] Found OpenCV library in: $OPENCV_PATH" -ForegroundColor Green
} else {
    Write-Host "[ERROR] OpenCV library not found in: $OPENCV_PATH" -ForegroundColor Red
    Write-Host "Please update OPENCV_PATH in this script or add to PATH" -ForegroundColor Yellow
    Read-Host "Press Enter to exit"
    exit 1
}

# Check if JAR exists
if (Test-Path $JAR_FILE) {
    Write-Host "[OK] Found application JAR: $JAR_FILE" -ForegroundColor Green
} else {
    Write-Host "[ERROR] JAR file not found: $JAR_FILE" -ForegroundColor Red
    Write-Host "Please run 'mvn clean package' first" -ForegroundColor Yellow
    Read-Host "Press Enter to exit"
    exit 1
}

# Check if OpenCV JAR exists
if (Test-Path $OPENCV_JAR) {
    Write-Host "[OK] Found OpenCV JAR: $OPENCV_JAR" -ForegroundColor Green
} else {
    Write-Host "[ERROR] OpenCV JAR not found: $OPENCV_JAR" -ForegroundColor Red
    Write-Host "Please verify OpenCV installation path" -ForegroundColor Yellow
    Read-Host "Press Enter to exit"
    exit 1
}

# Check Java version
Write-Host ""
Write-Host "Checking Java version..." -ForegroundColor Cyan
$javaVersion = java -version 2>&1 | Select-Object -First 1
Write-Host $javaVersion -ForegroundColor Gray

# Create logs directory if not exists
if (-not (Test-Path "logs")) {
    New-Item -ItemType Directory -Path "logs" | Out-Null
    Write-Host "[OK] Created logs directory" -ForegroundColor Green
}

# Set library path and run
Write-Host ""
Write-Host "Starting application..." -ForegroundColor Cyan
Write-Host "Library Path: $OPENCV_PATH" -ForegroundColor Gray
Write-Host "OpenCV JAR: $OPENCV_JAR" -ForegroundColor Gray
Write-Host ""

$env:PATH += ";$OPENCV_PATH"

# Get absolute paths
$absoluteJar = (Resolve-Path $JAR_FILE).Path
$absoluteOpenCVJar = (Resolve-Path $OPENCV_JAR).Path

java "-Djava.library.path=$OPENCV_PATH" -cp "$absoluteJar;$absoluteOpenCVJar" $MAIN_CLASS

Write-Host ""
Write-Host "Application closed." -ForegroundColor Cyan
