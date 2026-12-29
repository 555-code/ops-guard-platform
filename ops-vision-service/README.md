# 同学 A 接入指南：运维设备细粒度图像分类服务

## 1. 本地启动（端口 8001）
```bash
pip install -r requirements.txt
uvicorn main:app --host 127.0.0.1 --port 8001 --reload
```

## 2. 如何接入你的 PyTorch 模型
1. 将训练好的 `.pth` 权重放至 `weights/model.pth`（该目录大文件已配置在 `.gitignore`）。
2. 核对 `labels.json` 中的 `class_id` 和 `model_code`，确保与 `sql/schema.sql` 中 `ops_asset.model_code` 一一对应。
3. 打开 `inference.py`，仅需实现 `_load_pytorch_model()` 和 `_infer_with_pytorch()` 两处注释位，无需修改 `main.py` 路由契约。

## 3. 联调技巧（权重接入前）
未放置权重文件时服务自动以 `stub_mode: true` 启动：
- 文件名含 `s5735` / `h3c` / `cisco` / `usg` / `af` / `r740` 时会直接命中对应设备型号；
- 文件名含 `low` 或 `blur` 时会故意返回 `0.4820` 低置信度，用于演示前端黄色人工修正交互；
- 停止本服务即可测试 Spring Boot 的 `DEGRADED` 自动降级为手动选设备。
