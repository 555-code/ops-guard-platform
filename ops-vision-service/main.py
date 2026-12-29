"""
OpsGuard 细粒度设备图像分类微服务（FastAPI · 默认端口 8001）
契约参考：docs/详细设计文档.md 第 5.2 节
"""

from __future__ import annotations

from fastapi import FastAPI, File, Form, HTTPException, UploadFile
from fastapi.middleware.cors import CORSMiddleware
from PIL import UnidentifiedImageError

from inference import DeviceClassifier

MAX_IMAGE_BYTES = 10 * 1024 * 1024  # 10 MB
ALLOWED_CONTENT_TYPES = {"image/jpeg", "image/png", "image/webp", "image/jpg"}

app = FastAPI(
    title="OpsGuard Vision Classification Service",
    description="运维设备细粒度图像分类服务（ResNet + B-CNN + Attention）",
    version="1.0.0",
)

app.add_middleware(
    CORSMiddleware,
    allow_origins=["http://localhost:5173", "http://127.0.0.1:5173", "http://127.0.0.1:8080"],
    allow_methods=["GET", "POST"],
    allow_headers=["*"],
)

classifier = DeviceClassifier()


@app.get("/health")
def health_check() -> dict:
    """健康检查端点，供 Spring Boot 探活与答辩环境巡检使用。"""
    return {
        "status": "ok",
        "model_name": classifier.model_name,
        "num_classes": len(classifier.labels),
        "device": classifier.device,
        "stub_mode": classifier.stub_mode,
    }


@app.post("/api/v1/classify")
async def classify_device(
    file: UploadFile = File(..., description="运维设备照片（jpg/png/webp，<=10MB）"),
    top_k: int = Form(default=3, ge=1, le=10),
) -> dict:
    """接收单张设备照片，返回 Top-K 细粒度设备型号及置信度。"""
    if file.content_type and file.content_type.lower() not in ALLOWED_CONTENT_TYPES:
        raise HTTPException(status_code=400, detail=f"不支持的图片格式: {file.content_type}")

    raw_bytes = await file.read()
    if not raw_bytes:
        raise HTTPException(status_code=400, detail="上传图片内容为空")
    if len(raw_bytes) > MAX_IMAGE_BYTES:
        raise HTTPException(status_code=413, detail="图片大小超过 10MB 限制")

    try:
        top_results, inference_ms = classifier.predict(
            raw_bytes=raw_bytes,
            filename=file.filename or "upload.jpg",
            top_k=top_k,
        )
    except UnidentifiedImageError as exc:
        raise HTTPException(status_code=400, detail="无法解析图片内容，请确认上传有效图片文件") from exc

    return {
        "code": 200,
        "message": "success",
        "stub_mode": classifier.stub_mode,
        "inference_ms": inference_ms,
        "top_k": top_results,
    }
