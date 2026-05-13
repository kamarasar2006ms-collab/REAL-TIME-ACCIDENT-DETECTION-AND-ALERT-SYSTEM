# Accident Detection System - PowerShell Launcher
Write-Host "==================================================" -ForegroundColor Cyan
Write-Host "  Smart City Accident Detection System" -ForegroundColor Cyan
Write-Host "  Starting ReceiverApp..." -ForegroundColor Cyan
Write-Host "==================================================" -ForegroundColor Cyan
Write-Host ""

# Configuration
$OPENCV_LIB_PATH = "E:\JAVAPROJECT\opencv\build\java\x64"
$OPENCV_JAR = "E:\JAVAPROJECT\opencv\build\java\opencv-4120.jar"
$APP_JAR = "target\accident-detection-1.0.0-jar-with-dependencies.jar"
$APP_DIR = "E:\JAVAPROJECT\accident-detection"

# Change to app directory
Set-Location $APP_DIR

# Check if OpenCV DLL exists
if (-not (Test-Path "$OPENCV_LIB_PATH\opencv_java4120.dll")) {
    Write-Host "[ERROR] OpenCV library not found in: $OPENCV_LIB_PATH" -ForegroundColor Red
    Write-Host "Please update OPENCV_LIB_PATH in this script" -ForegroundColor Red
    pause
    exit 1
}

Write-Host "[OK] Found OpenCV library in: $OPENCV_LIB_PATH" -ForegroundColor Green

# Check if JAR exists
if (-not (Test-Path $APP_JAR)) {
    Write-Host "[ERROR] JAR file not found: $APP_JAR" -ForegroundColor Red
    Write-Host "Please run 'mvn clean package' first" -ForegroundColor Red
    pause
    exit 1
}

Write-Host "[OK] Found application JAR: $APP_JAR" -ForegroundColor Green

# Check if OpenCV JAR exists
if (-not (Test-Path $OPENCV_JAR)) {
    Write-Host "[ERROR] OpenCV JAR not found: $OPENCV_JAR" -ForegroundColor Red
    pause
    exit 1
}

Write-Host "[OK] Found OpenCV JAR: $OPENCV_JAR" -ForegroundColor Green

# Create logs directory
if (-not (Test-Path "logs")) {
    New-Item -ItemType Directory -Path "logs" | Out-Null
}

# Run application
Write-Host ""
Write-Host "Starting application..." -ForegroundColor Yellow
Write-Host ""

java "-Djava.library.path=$OPENCV_LIB_PATH" -jar "$APP_JAR"

Write-Host ""
Write-Host "Application closed." -ForegroundColor Cyan
pause
