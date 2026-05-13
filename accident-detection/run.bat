@echo off
REM Accident Detection System - Windows Batch Launcher

echo ==================================================
echo   Smart City Accident Detection System
echo   Starting ReceiverApp with Video Analyzer...
echo ==================================================
echo.

REM Configuration
set OPENCV_PATH=E:\JAVAPROJECT\opencv\build\java\x64
set OPENCV_JAR=E:\JAVAPROJECT\opencv\build\java\opencv-4120.jar
set JAR_FILE=target\accident-detection-1.0.0-jar-with-dependencies.jar

REM Check if OpenCV DLL exists
if not exist "%OPENCV_PATH%\opencv_java*.dll" (
    echo [ERROR] OpenCV library not found in: %OPENCV_PATH%
    echo Please update OPENCV_PATH in this script or add to PATH
    pause
    exit /b 1
)

echo [OK] Found OpenCV library in: %OPENCV_PATH%

REM Check if JAR exists
if not exist "%JAR_FILE%" (
    echo [ERROR] JAR file not found: %JAR_FILE%
    echo Please run 'mvn clean package' first
    pause
    exit /b 1
)

echo [OK] Found application JAR: %JAR_FILE%

REM Create logs directory
if not exist "logs" mkdir logs

REM Add OpenCV to PATH and run
echo.
echo Starting application...
set PATH=%PATH%;%OPENCV_PATH%

java -Djava.library.path="%OPENCV_PATH%" -cp "%JAR_FILE%;%OPENCV_JAR%" com.smartcity.ui.ReceiverApp

echo.
echo Application closed.
pause
