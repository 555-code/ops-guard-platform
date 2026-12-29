# OpsGuard Platform — 运维智能体查重与风险检索平台

基于 **Spring Boot 3 + Vue 3 + MySQL 8 + Python FastAPI** 的企业运维文档管理、SimHash+LSH 查重、细粒度设备图像分类与 RAG 安全风险研判一体化平台。

## 工程目录结构

```text
ops-guard-platform/
├── docs/                  # 团队详细设计文档（含 7 项核心决策、接口契约与 10 天排期）
├── sql/                   # MySQL 8.0 建表与初始化种子脚本 (schema.sql, 18 张表)
├── ops-backend/           # [Java 17 · Spring Boot 3 · :8080] 主后端（同学 B 底座/RAG + 同学 C 查重 + 同学 A 台账/大屏）
├── ops-frontend/          # [Vue 3 · Vite · Element Plus · :5173] 极简浅色运维工作台前端
└── ops-vision-service/    # [Python · FastAPI · :8001] 细粒度设备图像分类插件（同学 A）
```

## 快速启动顺序

### 1. 初始化数据库（MySQL 8.0+）
执行 `sql/schema.sql` 创建 `ops_guard_db` 库及 18 张核心表。

### 2. 启动 Python 视觉分类服务（可选，不启则后端自动降级）
```bash
cd ops-vision-service
pip install -r requirements.txt
uvicorn main:app --host 127.0.0.1 --port 8001 --reload
```
- 访问 `http://127.0.0.1:8001/health` 确认服务就绪。
- 未放置 `weights/model.pth` 时自动以**联调 Stub 模式**返回 `labels.json` 中的 Top-3 设备型号，方便全队第一天直接联调；同学 A 训练好权重后按 `inference.py` 注释替换加载逻辑即可。

### 3. 启动 Spring Boot 主后端（`:8080`）
1. 复制 `ops-backend/src/main/resources/application-local.yml.example` 为 `application-local.yml`（已被 `.gitignore` 忽略），填入本机 MySQL 密码及大模型 OpenAI 兼容 API Key（暂未配置 Key 时，SSE 研判会自动走联调演示降级输出，不阻塞前后端联调）。
2. 启动后端：
```bash
cd ops-backend
mvn spring-boot:run -Dspring-boot.run.profiles=local
```
- 首次启动后 `DataInitializer` 会为 3 个演示账号写入 BCrypt 密码哈希（账号：`admin` / `lead01` / `eng01`，本地开发默认口令见 `application.yml` 中 `ops.security.demo-password` 配置，生产部署务必修改或关闭）。

### 4. 启动 Vue 3 前端（`:5173`）
```bash
cd ops-frontend
npm install
npm run dev
```
- 打开浏览器访问 `http://localhost:5173`（Vite 已配置 `/api` 与 `/uploads` 反向代理到 `http://127.0.0.1:8080`）。

## 三人开发包路径分工（避免 Git 冲突）

| 成员 | 后端包路径 (`com.opsguard.*`) | 前端页面 (`ops-frontend/src/views/*`) | 独立服务 |
| :--- | :--- | :--- | :--- |
| **同学 A（细粒度图像分类）** | `vision`、`asset`、`dashboard` | `dashboard/`、`asset/`、工作台识别卡片 | `ops-vision-service/` |
| **同学 B（RAG + 智能体 + 底座）** | `common`、`system`、`rag`、`ticket` | `kb/`、`ticket/`、`system/`、工作台研判与追问 | — |
| **同学 C（SimHash + LSH 查重）** | `doc`、`plagiarism` | `doc/`、工作台查重卡片 | — |

详细架构、数据库 ER 与 JSON 接口契约请查阅 `docs/详细设计文档.md`。
