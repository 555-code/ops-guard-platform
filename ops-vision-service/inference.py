"""
同学 A 专属：细粒度设备图像分类推理封装模块（ResNet + B-CNN + 注意力机制）

接入说明：
1. 将训练好的权重文件放入 weights/model.pth，并确保 labels.json 的 class_id 与训练标签顺序一致。
2. 在 _load_pytorch_model() 中替换为你自己的 ResNet+B-CNN+Attention 网络结构与权重加载代码。
3. 在 _infer_with_pytorch() 中替换为真实的前向推理 + Softmax 概率输出。
4. 在权重尚未就位前，本类会自动以 stub_mode=True 返回确定性的 Top-K 模拟预测结果，
   保障 Spring Boot 与 Vue 前端第一天即可完整联调。
"""

from __future__ import annotations

import hashlib
import io
import json
import os
import time
from pathlib import Path
from typing import Any

from PIL import Image

BASE_DIR = Path(__file__).resolve().parent
LABELS_PATH = BASE_DIR / "labels.json"
DEFAULT_WEIGHTS_PATH = Path(os.getenv("VISION_WEIGHTS_PATH", str(BASE_DIR / "weights" / "model.pth")))


class DeviceClassifier:
    """运维设备细粒度图像分类器（支持 PyTorch 推理与联调 Stub 自动切换）。"""

    def __init__(self) -> None:
        self.model_name = "ResNet50-BCNN-Attention"
        self.device = "cpu"
        self.labels: list[dict[str, Any]] = self._load_labels()
        self.model: Any = None
        self.stub_mode: bool = True
        self._try_load_model()

    def _load_labels(self) -> list[dict[str, Any]]:
        if not LABELS_PATH.exists():
            raise FileNotFoundError(f"标签映射文件不存在: {LABELS_PATH}")
        with LABELS_PATH.open("r", encoding="utf-8") as f:
            data = json.load(f)
        return sorted(data, key=lambda item: int(item["class_id"]))

    def _try_load_model(self) -> None:
        """检测本地权重文件；存在且环境已装 PyTorch 时加载真实模型，否则回退至联调 Stub 模式。"""
        if not DEFAULT_WEIGHTS_PATH.exists():
            self.stub_mode = True
            return

        try:
            self.model = self._load_pytorch_model(DEFAULT_WEIGHTS_PATH)
            self.stub_mode = self.model is None
        except Exception as exc:  # noqa: BLE001
            # 权重加载异常时记录提示并保持 Stub，防止整个服务无法启动
            print(f"[ops-vision-service] 加载 PyTorch 模型失败，已回退 Stub 模式: {exc}")
            self.model = None
            self.stub_mode = True

    def _load_pytorch_model(self, weights_path: Path) -> Any:
        """
        [同学 A 替换位 #1] 加载你的 PyTorch ResNet + B-CNN + 注意力模型。

        示例：
            import torch
            from your_arch import FineGrainedBCNN
            self.device = "cuda" if torch.cuda.is_available() else "cpu"
            net = FineGrainedBCNN(num_classes=len(self.labels))
            state = torch.load(weights_path, map_location=self.device, weights_only=True)
            net.load_state_dict(state)
            net.to(self.device).eval()
            return net
        """
        _ = weights_path
        return None

    def _infer_with_pytorch(self, image: Image.Image, top_k: int) -> list[dict[str, Any]]:
        """
        [同学 A 替换位 #2] 执行图像预处理与模型前向推理，返回按置信度降序排列的 Top-K 列表。

        示例：
            import torch
            from torchvision import transforms
            preprocess = transforms.Compose([
                transforms.Resize((448, 448)),
                transforms.ToTensor(),
                transforms.Normalize(mean=[0.485, 0.456, 0.406], std=[0.229, 0.224, 0.225]),
            ])
            tensor = preprocess(image).unsqueeze(0).to(self.device)
            with torch.no_grad():
                logits = self.model(tensor)
                probs = torch.softmax(logits, dim=1).squeeze(0)
                values, indices = torch.topk(probs, k=min(top_k, len(self.labels)))
            return [
                {
                    "model_code": self.labels[idx]["model_code"],
                    "model_name": self.labels[idx]["model_name"],
                    "confidence": round(float(val), 4),
                }
                for val, idx in zip(values.tolist(), indices.tolist())
            ]
        """
        raise NotImplementedError("请在此处实现 PyTorch 推理逻辑")

    def _infer_stub(self, raw_bytes: bytes, filename: str, top_k: int) -> list[dict[str, Any]]:
        """
        联调演示 Stub：
        - 若文件名包含具体设备型号关键字（如 s5735 / h3c / cisco / usg / af / r740），优先命中对应设备；
        - 若文件名包含 'low' 或 'blur'，返回低置信度（0.48）用于测试前端人工修正交互；
        - 其余图片按内容哈希稳定映射到 labels.json 中的设备，保证重复上传结果一致。
        """
        lower_name = (filename or "").lower()
        keyword_map = [
            ("s5735", 0),
            ("h3c", 1),
            ("5560", 1),
            ("cisco", 2),
            ("isr", 2),
            ("usg", 3),
            ("6555", 3),
            ("af", 4),
            ("sangfor", 4),
            ("r740", 5),
            ("dell", 5),
        ]

        primary_idx = None
        for kw, idx in keyword_map:
            if kw in lower_name and idx < len(self.labels):
                primary_idx = idx
                break

        if primary_idx is None:
            digest = hashlib.sha256(raw_bytes).digest()
            primary_idx = digest[0] % len(self.labels)

        is_low_conf = ("low" in lower_name) or ("blur" in lower_name)
        base_scores = [0.4820, 0.2890, 0.1410] if is_low_conf else [0.9134, 0.0562, 0.0189]

        results: list[dict[str, Any]] = []
        count = min(max(top_k, 1), len(self.labels))
        for rank in range(count):
            label = self.labels[(primary_idx + rank) % len(self.labels)]
            score = base_scores[rank] if rank < len(base_scores) else round(0.01 / (rank + 1), 4)
            results.append(
                {
                    "model_code": label["model_code"],
                    "model_name": label["model_name"],
                    "confidence": score,
                }
            )
        return results

    def predict(self, raw_bytes: bytes, filename: str, top_k: int = 3) -> tuple[list[dict[str, Any]], int]:
        """校验图片格式并执行分类，返回 (top_k 结果列表, 推理耗时ms)。"""
        start = time.perf_counter()
        image = Image.open(io.BytesIO(raw_bytes)).convert("RGB")

        if not self.stub_mode and self.model is not None:
            top_results = self._infer_with_pytorch(image, top_k)
        else:
            top_results = self._infer_stub(raw_bytes, filename, top_k)

        elapsed_ms = max(1, int((time.perf_counter() - start) * 1000))
        return top_results, elapsed_ms
