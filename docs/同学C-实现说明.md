# 同学 C 任务完成说明（SimHash + LSH 查重 / 文档管理）

> 对应《详细设计文档》第 1.1、3、5.3、7 章中同学 C 的职责范围。本说明用于答辩/报告快速核对实现内容。

## 1. 完成清单

| 任务 | 实现位置 | 说明 |
| :--- | :--- | :--- |
| 多格式文档解析 | `doc/service/DocumentParserService.java` | 支持 `.docx`（Apache POI）、`.pdf`（PDFBox）、`.md`/`.txt`；UTF-8 带 BOM / GB18030 自动解码；去除 HTML/Markdown 标记与多余空白 |
| 文本规范化 | `doc/service/TextNormalizer.java` | 去除脚本/HTML 标签、Markdown 图片/链接/标题/加粗/列表/表格符号，合并空白 |
| 64 位 SimHash 算法 | `plagiarism/service/SimHashAlgorithm.java` | jieba 中文分词 + 英文/设备型号词元 + 中文 2-gram 兜底；停用词过滤；TF 权重；64 位 FNV-1a；64 维加权向量；`>0` 置 1 |
| 4×16 LSH 分桶与召回 | `plagiarism/service/SimHashLshService.java` | `bucket1~4` 按 bits 63..48 / 47..32 / 31..16 / 15..0 切分；OR 条件召回；候选不足 Top-K 时最近 200 篇兜底；海明距离精排 |
| 查重记录与索引落库 | `plagiarism/service/SimHashLshService.java` | `ops_simhash_index` 按 doc_id upsert；`ops_plagiarism_record` 写入 Top-K 明细 JSON、最小距离、最高相似度、预警标记、耗时 |
| 历史种子文档自动补索引 | `plagiarism/service/SimHashIndexBootstrap.java` | 启动时为未建索引的文档补齐 SimHash+LSH 索引 |
| 树形文档目录 CRUD | `doc/service/DocCategoryService.java`、`doc/controller/DocController.java` | 目录树查询、新增、编辑、删除；校验父目录、重名、父子环、删除前子目录/文档占用 |
| 文档管理 CRUD | `doc/service/DocumentManageService.java` | 文件上传/在线录入新增、编辑草稿、删除草稿、提交审核；工程师仅见已发布与本人文档；内容变化自动重新查重 |
| 文档审核发布流 | `doc/service/DocumentManageService.java` | 审批通过/驳回；仅待审核可审；驳回必填意见；通过时可选同步切片入安全知识库 |
| 查重历史与详情对比 | `plagiarism/controller/PlagiarismController.java` | 分页筛选（仅预警/文档/标题）；详情返回被检正文 + Top-K 相似文档距离、相似度、摘要、完整正文；权限隔离 |
| 重新查重 | `POST /api/plagiarism/check/{docId}` | 对已有文档重新计算指纹并生成查重记录 |
| EasyExcel 导出 | `GET /api/plagiarism/export`、`GET /api/docs/export` | 查重统计报表与文档清单 `.xlsx` 导出，支持筛选条件 |
| 前端页面 | `ops-frontend/src/views/doc/*.vue`、`api/doc.js` | 文档与目录管理页、查重报告对比页、文档审核中心；工作台查重卡片补充候选数与相似度格式化 |
| 演示种子数据 | `sql/schema.sql` 第 7 节 | 预置 15 篇运维文档，含 3 组高相似案例 |
| 单元测试 | `ops-backend/src/test/java/com/opsguard/{doc,plagiarism}/**` | 19 项测试全部通过 |

## 2. SimHash + LSH 算法参数（与详细设计文档 5.3 一致）

1. **预处理**：去除 HTML/Markdown 标记 → 统一空白 → 转小写；中文之间的空白还原为连续中文块。
2. **特征提取**：
   - 英文/设备型号/IP 等 ASCII 词元（如 `hw-s5735-l24t4s`）：每次出现权重 `+3`；
   - jieba 分词（`SegMode.SEARCH`）中文词：每次出现权重 `+2`；
   - 中文 2-gram：每次出现权重 `+1`（作为分词边界变化的鲁棒兜底）；
   - 过滤中英文停用词与过短纯数字。
3. **64 位 SimHash**：每个特征做 64 位 FNV-1a 哈希，按权重累加 64 维向量；向量值 `> 0` 置 `1`，否则置 `0`；结果以 16 位小写十六进制保存（BIGINT UNSIGNED 用 `BigInteger` 无符号映射，避免溢出）。
4. **LSH 分桶**：
   - `bucket1 = (hash >>> 48) & 0xFFFF`
   - `bucket2 = (hash >>> 32) & 0xFFFF`
   - `bucket3 = (hash >>> 16) & 0xFFFF`
   - `bucket4 = hash & 0xFFFF`
5. **召回**：`WHERE bucket_1=? OR bucket_2=? OR bucket_3=? OR bucket_4=?`，排除自身；候选不足 Top-K（默认 5）时补充最近 200 篇文档做全量海明距离兜底。
6. **相似度**：`similarity = (64 - hammingDistance) / 64.0 * 100`，保留 2 位小数；默认 `hammingDistance <= 12`（相似度 ≥ 81.25%）触发查重预警。

## 3. 接口清单

### 文档与目录

- `GET /api/doc/categories/tree`：目录树
- `POST /api/doc/categories`：新增目录（ADMIN / OPS_LEAD）
- `PUT /api/doc/categories/{id}`：编辑目录（ADMIN / OPS_LEAD）
- `DELETE /api/doc/categories/{id}`：删除目录（ADMIN / OPS_LEAD；有子目录/文档时拒绝）
- `GET /api/docs`：分页查询，参数 `current`、`size`、`keyword`（标题/正文）、`categoryId`（含子目录）、`auditStatus`、`startTime`、`endTime`
- `GET /api/docs/{id}`：文档详情（按角色过滤可见性）
- `POST /api/docs`：`multipart/form-data`，`title`、`categoryId`、`file` 或 `content` 二选一；保存后立即查重
- `PUT /api/docs/{id}`：编辑草稿/已驳回文档（标题、目录、正文或替换文件）；内容变化自动重新查重
- `DELETE /api/docs/{id}`：删除草稿/已驳回文档，同步清理索引与查重记录
- `POST /api/docs/parse`：上传文件试解析预览正文
- `PUT /api/docs/{id}/submit-audit`：提交审核
- `PUT /api/docs/{id}/audit`：主管审核（2-发布 / 3-驳回；`syncToKb=true` 时同步知识库）
- `GET /api/docs/export`：按筛选条件导出文档清单 `.xlsx`

### 查重

- `GET /api/plagiarism/records`：分页查询，参数 `current`、`size`、`alertOnly`、`docId`、`keyword`
- `GET /api/plagiarism/records/{id}`：查重详情（被检正文 + Top-K 相似文档海明距离、相似度、摘要、正文）
- `POST /api/plagiarism/check/{docId}`：重新查重
- `GET /api/plagiarism/export`：导出查重统计报表 `.xlsx`，支持 `alertOnly`、`keyword`

> 权限：工程师仅能查看本人提交的查重记录与已发布文档；管理员/运维主管可查看全部。文档编辑/删除/提审仅限本人或管理员/主管，且仅限草稿/已驳回状态。

## 4. 前端页面

- **文档与目录管理**：目录树新增/编辑/删除；文档标题/正文/状态/时间范围筛选；新增文档（上传文件自动解析预览 / 在线录入）；编辑草稿、提交审核、删除、重新查重；导出文档清单；正文抽屉预览。
- **查重报告记录**：记录分页、仅预警筛选、按标题搜索、Excel 导出；对比抽屉展示被检文档与 Top-K 相似历史文档全文、海明距离与相似度。
- **文档审核中心**：待审文档分页/搜索、正文预览、通过发布（可选同步知识库）、驳回必填原因。
- **智能分析工作台**：查重卡片展示最高相似度（2 位小数）、最小海明距离、64 位指纹、LSH 候选数与 Top-K 相似文档。

## 5. 演示数据与启动

`sql/schema.sql` 末尾已预置 15 篇历史运维文档（来自原设计文档 Day 7–8 的演示数据要求），其中：

- 第 1–2 篇：交换机端口风暴复盘（海明距离 0）
- 第 3–4 篇：防火墙会话表打满复盘（海明距离 6）
- 第 5–6 篇：服务器 RAID 电池告警巡检（海明距离 2）
- 其余文档两两距离均 > 12，不会误报。

导入 `sql/schema.sql` 后启动后端，`SimHashIndexBootstrap` 会自动为这 15 篇文档建立 SimHash + LSH 索引。上传/录入类似文档即可在工作台看到查重预警与相似历史文档。

## 6. 测试与构建

```bash
# 后端单元测试（19 项）
cd ops-backend
mvn clean test

# 前端生产构建
cd ops-frontend
npm run build
```

测试覆盖：SimHash 确定性、海明距离与相似度公式、LSH 4×16 分桶、鸽巢原理、HTML/Markdown 标记鲁棒性、停用词过滤、空文本、docx/pdf/md/txt 解析、服务层召回排序与落库、15 篇种子文档的 3 组相似案例与无误报校验。
