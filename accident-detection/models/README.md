# Models Directory

Place your pre-trained model files here:

## YOLOv5 ONNX
- Download from: https://github.com/ultralytics/yolov5/releases
- File: `yolov5s.onnx` (small), `yolov5m.onnx` (medium), etc.

## YOLOv8 ONNX
- Export from ultralytics Python package
- Or download from: https://github.com/ultralytics/ultralytics

## YOLOv4 Darknet
- Config: `yolov4.cfg`
- Weights: `yolov4.weights`
- Download from: https://github.com/AlexeyAB/darknet

## SSD Models
- MobileNet-SSD ONNX or Caffe models
- Download from OpenCV model zoo

## Class Names
- `coco.names` - 80 COCO classes (already included)

## Example Structure:
```
models/
├── coco.names
├── yolov5s.onnx
├── yolov8n.onnx
└── README.md
```

**Note**: Model files are excluded from Git (.gitignore). Download separately.
