# 同学 C 模块测试流程（文档管理 + SimHash/LSH 查重）

> 适用版本：当前仓库同学 C 实现（`doc/`、`plagiarism/`、`views/doc/`）。
> 目标：验证多格式文档解析、树形目录/文档 CRUD、审核发布流、64 位 SimHash + 4×16 LSH 查重、查重详情对比、Excel 导出及角色权限。

---

## 1. 测试环境准备

| 组件 | 要求 | 检查命令 |
| :--- | :--- | :--- |
| JDK | 17 及以上（项目当前使用 21 可编译） | `java -version` |
| Maven | 3.9+ | `mvn -v` |
| Node.js / npm | Node 18+ / npm 9+ | `node -v`、`npm -v` |
| MySQL | 8.0+ | `mysql --version` |
| 浏览器 | Chrome / Edge 最新版 | — |

### 1.1 初始化数据库

> `sql/schema.sql` 包含 `DROP TABLE`，请使用测试库或确认已备份现有数据。

```bash
mysql -u root -p < sql/schema.sql
```

确认生成 `ops_guard_db`，且包含 15 篇演示文档和 3 组相似案例。

### 1.2 配置后端

在 `ops-backend/src/main/resources/application-local.yml` 配置本机 MySQL 账号密码（该文件不入库）；或通过环境变量：

```powershell
$env:DB_HOST = '127.0.0.1'
$env:DB_PORT = '3306'
$env:DB_NAME = 'ops_guard_db'
$env:DB_USERNAME = 'root'
$env:DB_PASSWORD = '你的MySQL密码'
```

演示账号：`admin` / `lead01` / `eng01`，默认口令 `OpsGuard@2026`（`ops.security.demo-password`，可用环境变量 `OPS_DEMO_PASSWORD` 覆盖）。

### 1.3 启动后端

```bash
cd ops-backend
mvn spring-boot:run -Dspring-boot.run.profiles=local
```

启动成功后检查：

```powershell
Invoke-RestMethod http://127.0.0.1:8080/api/health
```

预期返回 `code=200`、`data.status=UP`。启动日志中应出现类似：

```text
已为 15 篇缺失索引的运维文档补齐 SimHash+LSH 索引
```

### 1.4 启动前端

```bash
cd ops-frontend
npm install
npm run dev
```

浏览器访问 `http://localhost:5173`。

---

## 2. 自动化测试（先执行）

### 2.1 后端测试

```bash
cd ops-backend
mvn clean test
```

预期结果：**Tests run: 19, Failures: 0, Errors: 0, Skipped: 0**。

| 测试类 | 用例数 | 验证点 |
| :--- | :---: | :--- |
| `SimHashAlgorithmTest` | 10 | 确定性、相似/无关文本距离、HTML/Markdown 鲁棒性、停用词、空文本、相似度公式、LSH 分桶、无符号十六进制、鸽巢原理 |
| `DocumentParserServiceTest` | 5 | Markdown 标记清理、GBK 编码回退、docx 解析、PDF 解析、非法/空文件拒绝 |
| `SimHashLshServiceTest` | 2 | 召回候选、海明距离精排、Top-K 明细、索引 upsert、空文档拒绝 |
| `SeedDocSimilarityTest` | 1 | 15 篇种子文档、3 组相似案例 ≤12 且其余文档不误报 |
| `OpsGuardCoreTest` | 1 | 底座 JWT/BCrypt/MyBatis 兼容性 |

单独执行算法测试：

```bash
mvn -q -Dtest=SimHashAlgorithmTest,SeedDocSimilarityTest test
```

### 2.2 前端构建

```bash
cd ops-frontend
npm run build
```

预期：构建成功无语法错误（仅允许 Vite 的 chunk 体积提示）。

---

## 3. 数据库与种子数据验证

启动后在 MySQL 执行：

```sql
USE ops_guard_db;

-- 1) 文档与索引数量
SELECT COUNT(*) AS doc_count FROM ops_document;
SELECT COUNT(*) AS index_count FROM ops_simhash_index;

-- 2) 抽查索引字段（每个文档应有 16 位 fingerprint 和 4 个桶）
SELECT d.id, d.title, i.simhash_hex, i.bucket_1, i.bucket_2, i.bucket_3, i.bucket_4
FROM ops_document d
JOIN ops_simhash_index i ON i.doc_id = d.id
ORDER BY d.id
LIMIT 20;

-- 3) 查重记录
SELECT id, doc_id, candidate_count, min_hamming_distance, max_similarity,
       is_duplicate_alert, cost_ms
FROM ops_plagiarism_record
ORDER BY id DESC
LIMIT 10;

-- 4) 审核发布后知识库切片（syncToKb=true 时）
SELECT source_doc_id, COUNT(*) AS chunk_count
FROM kb_knowledge_chunk
GROUP BY source_doc_id;
```

预期：

- `doc_count >= 15`，`index_count = doc_count`（所有非空正文文档均建立索引）；
- 种子文档 1–2、3–4、5–6 的海明距离分别约为 0、6、2；
- 新上传/编辑文档后，索引表中对应 `doc_id` 有记录，且查重记录新增一条。

---

## 4. 接口测试

> 以下使用 PowerShell 7 示例。先登录获取令牌。

```powershell
$base = 'http://127.0.0.1:8080/api'

function Login($username, $password = 'OpsGuard@2026') {
  return (Invoke-RestMethod -Method Post -Uri "$base/auth/login" `
    -ContentType 'application/json; charset=utf-8' `
    -Body (@{ username = $username; password = $password } | ConvertTo-Json)).data.token
}

$engHeaders  = @{ Authorization = "Bearer $(Login 'eng01')" }
$leadHeaders = @{ Authorization = "Bearer $(Login 'lead01')" }
$adminHeaders= @{ Authorization = "Bearer $(Login 'admin')" }
```

### 4.1 认证与权限基础

| 编号 | 操作 | 预期 |
| :--- | :--- | :--- |
| T-AUTH-01 | 不带 Header 请求 `GET /api/docs` | HTTP 401，`code=401` |
| T-AUTH-02 | 使用错误密码登录 | `code=401`，提示账号或密码错误 |
| T-AUTH-03 | 分别登录 `admin/lead01/eng01` | 返回 token、用户角色与动态菜单 |
| T-AUTH-04 | 工程师访问 `POST /api/doc/categories` | `code=403` |
| T-AUTH-05 | 工程师访问 `PUT /api/docs/{id}/audit` | `code=403` |

### 4.2 树形目录接口

| 编号 | 操作 | 预期 |
| :--- | :--- | :--- |
| T-CAT-01 | `GET /api/doc/categories/tree` | 返回树形目录，`故障排查与复盘` 下包含 `交换路由故障`、`安全攻击处置` |
| T-CAT-02 | 主管 `POST /api/doc/categories`，`{"parentId":0,"categoryName":"测试目录","sortOrder":9}` | `code=200`，返回新目录 ID |
| T-CAT-03 | 主管 `PUT /api/doc/categories/{id}`，修改名称/排序/说明 | 返回更新后的目录 |
| T-CAT-04 | 新增子目录后删除父目录 `DELETE /api/doc/categories/{parentId}` | `code=400`，提示存在子目录 |
| T-CAT-05 | 目录下存在文档时删除该目录 | `code=400`，提示存在文档 |
| T-CAT-06 | 编辑目录把 `parentId` 改为自身或其子目录 | `code=400`，提示不能移动到子目录/自身 |
| T-CAT-07 | 同一父目录下新增同名目录 | `code=400`，提示同名目录已存在 |
| T-CAT-08 | 删除空子目录及空父目录 | `code=200` |

示例：

```powershell
$newCat = (Invoke-RestMethod -Method Post -Uri "$base/doc/categories" -Headers $leadHeaders `
  -ContentType 'application/json; charset=utf-8' `
  -Body (@{ parentId = 0; categoryName = '测试目录'; sortOrder = 9; description = '测试用' } | ConvertTo-Json)).data
$newCat.id

Invoke-RestMethod -Method Put -Uri "$base/doc/categories/$($newCat.id)" -Headers $leadHeaders `
  -ContentType 'application/json; charset=utf-8' `
  -Body (@{ parentId = 0; categoryName = '测试目录-改名'; sortOrder = 10; description = '已更新' } | ConvertTo-Json)

Invoke-RestMethod -Method Delete -Uri "$base/doc/categories/$($newCat.id)" -Headers $leadHeaders
```

### 4.3 文档新增、解析与查重索引

| 编号 | 操作 | 预期 |
| :--- | :--- | :--- |
| T-DOC-01 | 工程师 `POST /api/docs`（`-Form`：`title`、`categoryId=2`、`content`） | `code=200`；返回 `document`（`auditStatus=0`、`sourceType=MANUAL`、`wordCount`）和 `plagiarism`（`recordId`、16 位 `simhashHex`、`matchedDocs`、`isAlert`） |
| T-DOC-02 | 上传 `.md` 文件新建文档 | `sourceType=UPLOAD`、`fileType=md`、`plainContent` 已去除标题/加粗等 Markdown 标记 |
| T-DOC-03 | `POST /api/docs/parse` 依次上传 `.docx`、`.pdf`、`.md`、`.txt` | 返回 `fileName`、`wordCount`、`plainContent`，正文可读 |
| T-DOC-04 | 上传 `.doc` 或不支持格式 | `code=400`，提示不支持格式 |
| T-DOC-05 | 上传空文件或纯空白文档 | `code=400`，提示文档为空/无法提取文本 |
| T-DOC-06 | 标题为空或目录不存在 | `code=400` |
| T-DOC-07 | 文件与在线正文都不传 | `code=400` |
| T-DOC-08 | 上传 GBK 编码的 `.txt` | 中文正常解析，无乱码 |
| T-DOC-09 | 新建后查询 `ops_simhash_index` 与 `ops_plagiarism_record` | 对应文档各有 1 条索引与查重记录 |

示例（在线录入）：

```powershell
$content = @'
故障时间 2026-10-18 21:30，综合楼南310机柜A-U12 华为 CloudEngine S5735-L24T4S 交换机 CPU 利用率持续升高至 96%，业务网段出现大面积丢包。
通过 display stp brief 排查发现接入层两台交换机之间因新上线网线形成二层环路，生成树收敛异常并引发广播风暴。
处置过程：登录核心交换机执行 display cpu-usage 与 display stp brief 确认环路端口；在接入层端口配置 stp edged-port enable 并 shutdown 临时降级；清理错误接线并恢复生成树。
复盘结论：新员工误接网线是根因，后续所有接入端口启用 BPDU 保护并纳入日常巡检。
'@

$created = Invoke-RestMethod -Method Post -Uri "$base/docs" -Headers $engHeaders -Form @{
  title = '测试-相似端口风暴文档'
  categoryId = '2'
  content = $content
}
$docId = $created.data.document.id
$created.data.document
$created.data.plagiarism
```

示例（文件上传）：

```powershell
$file = Get-Item '.\test.docx'
$uploaded = Invoke-RestMethod -Method Post -Uri "$base/docs" -Headers $engHeaders -Form @{
  title = '测试-上传文档'
  categoryId = '2'
  file = $file
}
$uploaded.data.document
```

### 4.4 文档分页、编辑、删除与权限隔离

| 编号 | 操作 | 预期 |
| :--- | :--- | :--- |
| T-QUERY-01 | `GET /api/docs?current=1&size=10` | 返回分页对象 `records/total` |
| T-QUERY-02 | `keyword` 搜索标题或正文关键字 | 仅返回标题或正文匹配的文档 |
| T-QUERY-03 | `categoryId=2` | 返回目录 2 及其子目录（4、5）下的文档 |
| T-QUERY-04 | `auditStatus=1` | 仅返回待审核文档 |
| T-QUERY-05 | `startTime=2026-12-29&endTime=2026-12-29` | 按创建日期过滤；仅日期时起始为 00:00:00、结束为 23:59:59 |
| T-QUERY-06 | 非法时间格式 `startTime=abc` | `code=400` |
| T-QUERY-07 | 工程师访问主管创建的草稿 `GET /api/docs/{id}` | `code=403` |
| T-QUERY-08 | 工程师访问已发布文档 | `code=200` |
| T-QUERY-09 | 工程师编辑主管草稿 `PUT /api/docs/{id}` | `code=403` |
| T-QUERY-10 | 工程师编辑本人草稿 | `code=200`，且 `auditStatus` 重置为 `0` |
| T-QUERY-11 | 编辑内容后重新查重 | `plagiarism` 返回新记录，索引表 `simhash_hex` 更新 |
| T-QUERY-12 | 删除本人草稿 | `code=200`，文档/索引/查重记录清理成功（无分析任务时） |
| T-QUERY-13 | 删除待审核或已发布文档 | `code=400` |
| T-QUERY-14 | 删除已关联智能分析任务的文档 | `code=400` |

编辑示例：

```powershell
$updated = Invoke-RestMethod -Method Put -Uri "$base/docs/$docId" -Headers $engHeaders -Form @{
  title = '测试-相似端口风暴文档（已编辑）'
  categoryId = '2'
  content = $content + "`n补充：已复核端口环路检测配置。"
}
$updated.data.document
$updated.data.plagiarism
```

### 4.5 提审与审核发布流

| 编号 | 操作 | 预期 |
| :--- | :--- | :--- |
| T-AUDIT-01 | 工程师 `PUT /api/docs/{id}/submit-audit`（草稿） | `code=200`，`auditStatus=1` |
| T-AUDIT-02 | 对已提交/已发布文档再次提审 | `code=400` |
| T-AUDIT-03 | 主管 `PUT /api/docs/{id}/audit`，`auditStatus=2`、`syncToKb=false` | `code=200`，`auditStatus=2`，`syncedToKb=0`，`auditorId`/`auditedAt` 已写入 |
| T-AUDIT-04 | 主管审核 `auditStatus=3` 且 `auditRemark` 为空 | `code=400`，提示填写审核意见 |
| T-AUDIT-05 | 主管驳回并填写意见 | `auditStatus=3`；工程师可编辑后重新提审 |
| T-AUDIT-06 | 主管审核通过且 `syncToKb=true` | `auditStatus=2`，`syncedToKb=1`，`kb_knowledge_chunk` 新增切片 |
| T-AUDIT-07 | 审核非待审核状态的文档 | `code=400` |
| T-AUDIT-08 | 使用非法 `auditStatus`（如 9） | `code=400` |

审核示例：

```powershell
Invoke-RestMethod -Method Put -Uri "$base/docs/$docId/submit-audit" -Headers $engHeaders

Invoke-RestMethod -Method Put -Uri "$base/docs/$docId/audit" -Headers $leadHeaders `
  -ContentType 'application/json; charset=utf-8' `
  -Body (@{ auditStatus = 2; auditRemark = '规范完整，准予发布'; syncToKb = $false } | ConvertTo-Json)
```

### 4.6 SimHash + LSH 查重核心

| 编号 | 操作 | 预期 |
| :--- | :--- | :--- |
| T-PLAG-01 | 新建文档，正文与种子文档《2026-10 核心交换机 S5735 端口风暴故障复盘》相同或仅少量增删 | `isAlert=true`；`minHammingDistance <= 12`；`maxSimilarity >= 81.25`；`matchedDocs` 包含该历史文档 |
| T-PLAG-02 | 新建与运维内容无关的文档（如菜谱/天气描述） | `isAlert=false`，`minHammingDistance > 12` |
| T-PLAG-03 | 校验响应相似度公式 | `maxSimilarity == round((64 - minHammingDistance) / 64 * 100, 2)` |
| T-PLAG-04 | 校验指纹格式 | `simhashHex` 长度为 16，仅包含 `0-9a-f` |
| T-PLAG-05 | 校验 LSH 召回 | `candidateCount` 为命中候选数；`matchedDocs` 数量不超过 Top-K（默认 5） |
| T-PLAG-06 | 编辑正文后重新查重 | 索引 upsert，无重复 `doc_id` 索引；新增一条查重记录 |
| T-PLAG-07 | `GET /api/plagiarism/records?alertOnly=1` | 仅返回 `isDuplicateAlert=1` 的记录 |
| T-PLAG-08 | `GET /api/plagiarism/records?keyword=端口风暴` | 仅返回标题匹配的记录 |
| T-PLAG-09 | `GET /api/plagiarism/records/{id}` | 返回 `record`、`document`、`matchedDocs`；每个匹配项含 `docId/title/hammingDistance/similarity/summary/content/contentPreview` |
| T-PLAG-10 | 主管/管理员查看任意记录详情 | `code=200` |
| T-PLAG-11 | 工程师查看他人提交的查重记录详情 | `code=403` |
| T-PLAG-12 | 工程师查询查重列表/导出 | 仅含本人提交的文档记录 |
| T-PLAG-13 | `POST /api/plagiarism/check/{docId}` | 返回新的 `recordId` 与查重结果 |
| T-PLAG-14 | 查重报文结构 | 与设计文档 5.4 阶段一 `plagiarism` 字段一致：`recordId/simhashHex/maxSimilarity/minHammingDistance/isAlert/matchedDocs` |

查重记录与详情示例：

```powershell
Invoke-RestMethod -Uri "$base/plagiarism/records?current=1&size=10&alertOnly=1" -Headers $engHeaders

$records = (Invoke-RestMethod -Uri "$base/plagiarism/records?current=1&size=10" -Headers $leadHeaders).data
$recordId = $records.records[0].id
Invoke-RestMethod -Uri "$base/plagiarism/records/$recordId" -Headers $leadHeaders

Invoke-RestMethod -Method Post -Uri "$base/plagiarism/check/$docId" -Headers $engHeaders
```

### 4.7 Excel 导出

| 编号 | 操作 | 预期 |
| :--- | :--- | :--- |
| T-EXP-01 | `GET /api/plagiarism/export` | 下载 `.xlsx`；列包含记录ID、文档ID、文档标题、SimHash 指纹、LSH 召回候选数、最小海明距离、最高相似度、预警状态、最相似文档、耗时、检测时间 |
| T-EXP-02 | `GET /api/plagiarism/export?alertOnly=1&keyword=风暴` | 仅导出筛选后的记录 |
| T-EXP-03 | `GET /api/docs/export?auditStatus=2&categoryId=2` | 下载文档清单 `.xlsx`，列包含文档ID、标题、所属目录、来源、字数、审核状态、审核意见、知识库同步状态、创建/更新时间 |
| T-EXP-04 | 工程师导出查重报表 | 仅包含本人提交的记录 |
| T-EXP-05 | 用 Excel/WPS 打开导出文件 | 无损坏，中文正常，行数与页面筛选结果一致 |

```powershell
Invoke-WebRequest -Uri "$base/plagiarism/export" -Headers $engHeaders -OutFile '.\查重报告.xlsx'
Invoke-WebRequest -Uri "$base/docs/export" -Headers $engHeaders -OutFile '.\文档清单.xlsx'
```

### 4.8 与联合分析工作台联动（同学 B 编排入口）

| 编号 | 操作 | 预期 |
| :--- | :--- | :--- |
| T-INT-01 | `POST /api/analysis/submit`，上传文档正文（可不传设备照片） | 返回 `taskId`、`docId`、`plagiarism`（同 4.6 结构）；`ops_analysis_task.plagiarism_status=SUCCESS` |
| T-INT-02 | 提交与历史文档近似的文档 | `plagiarism.isAlert=true`，工作台左侧卡片显示预警、相似度、海明距离、指纹与 Top-K |
| T-INT-03 | 检查数据库 | `ops_simhash_index`、`ops_plagiarism_record.task_id` 正确关联任务；索引按 `doc_id` 唯一 |
| T-INT-04 | 文档流程中提交的分析文档执行删除 | 因已关联任务应返回 `code=400` |

```powershell
$analysis = Invoke-RestMethod -Method Post -Uri "$base/analysis/submit" -Headers $engHeaders -Form @{
  title = '联调-近似广播风暴案例'
  categoryId = '2'
  content = $content
}
$analysis.data
```

---

## 5. 前端页面测试

### 5.1 文档与目录管理页 `/doc/list`

1. 使用 `lead01` 登录：目录树显示，节点右侧出现“编辑/删除”，顶部出现“新增目录”。
2. 新增顶级目录、子目录、编辑名称/排序、删除空目录；有子目录或文档的目录删除时出现错误提示。
3. 点击目录筛选文档；验证关键词、审核状态、时间范围筛选与重置。
4. 点击“新增文档”：
   - 在线录入：填写标题、选择目录、录入正文，保存后提示查重结果；
   - 上传文件：选择 `.md/.docx/.pdf/.txt` 后显示解析预览，保存后 `来源=文件上传`；
   - 上传非法格式/空文件时提示错误。
5. 对于草稿/已驳回文档：显示“编辑/提交审核/重新查重/删除”；编辑保存后状态回到草稿；提交审核后状态变为“待审核”且操作按钮符合权限。
6. 点击“查看”打开正文抽屉；点击“重新查重”显示新的相似度/距离提示。
7. 点击“导出文档清单”，浏览器下载 `.xlsx` 且能用 Excel/WPS 打开。
8. 使用 `eng01` 登录：目录树无编辑/删除按钮，顶部无“新增目录”；不能看到主管的草稿，仅可编辑本人草稿。
9. 浏览器控制台无报错，Network 中相关接口返回 200。

### 5.2 查重报告记录页 `/doc/plagiarism`

1. 列表展示记录ID、文档ID、SimHash 指纹、LSH 候选数、最小海明距离、最高相似度（两位小数）、预警状态、耗时、检测时间。
2. 勾选“仅查看疑似重复预警记录”列表刷新；按标题搜索；点击“查询”。
3. 点击“查看对比”：
   - 顶部显示被检文档标题、最高相似度、最小海明距离、64 位指纹、耗时；
   - 左侧显示被检文档全文；
   - 右侧显示 Top-K 相似历史文档，每项显示标题、相似度、海明距离、摘要及完整正文；
   - 页面可滚动查看长文档。
4. 点击“导出查重 Excel 报表”，下载 `.xlsx`；验证预警筛选/标题筛选生效。
5. 使用 `eng01` 和 `lead01` 分别验证数据可见范围。

### 5.3 文档审核中心 `/doc/audit`

1. 使用 `lead01` 登录，能看到“文档审核中心”菜单及待审核文档。
2. 搜索待审文档标题/正文关键词。
3. 点击“查看正文”弹出抽屉，显示完整纯文本。
4. 点击“通过发布”：
   - 默认勾选“自动切片并同步写入安全知识库”，确认后文档列表移除，`ops_document` 状态为已发布；
   - 取消勾选时 `synced_to_kb=0`，知识库不新增切片。
5. 点击“驳回”：不填原因直接提交应提示必填；填写原因后文档变为已驳回，工程师端可编辑重提。
6. 使用 `eng01` 直接访问 `/doc/audit` 或调用审核接口应无权限/403。

### 5.4 智能分析工作台查重卡片 `/analysis`

1. 上传/录入一篇与历史种子文档近似的巡检内容，提交阶段一。
2. 左侧查重卡片显示：
   - 疑似重复预警/相似度正常标签；
   - 最高相似度（两位小数）；
   - 最小海明距离 / 64；
   - 64 位 SimHash 指纹；
   - LSH 候选数与 Top-K 相似历史文档（标题、相似度、距离、摘要）。
3. 新建一篇无关内容，验证不触发预警且 Top-K 为空时显示空状态提示。
4. 验证工作台与文档管理页中同一文档的指纹、距离、相似度一致。

---

## 6. 异常与边界测试清单

| 编号 | 场景 | 预期 |
| :--- | :--- | :--- |
| E-01 | 缺少/过期/伪造 JWT | 401，提示重新登录 |
| E-02 | 空标题、空正文、非法目录 | 400，明确错误信息 |
| E-03 | 不支持的文档格式、损坏的 docx/pdf | 400，不产生脏文档/索引 |
| E-04 | 空白文档上传 | 400 |
| E-05 | 20MB 以上文件 | 413，提示超过上传限制 |
| E-06 | 重复提交/重复点击 | 不产生重复索引（doc_id 唯一），必要时给出业务提示 |
| E-07 | 并发编辑/查重同一文档 | 数据一致，无重复索引记录 |
| E-08 | 目录成环、删除占用目录 | 400 |
| E-09 | 对非草稿/非待审核状态执行编辑/审核/提审 | 400 |
| E-10 | 时间格式错误、分页参数异常 | 400 或按默认值安全处理 |
| E-11 | 空索引表（全新库仅 1 篇文档）触发 LSH 兜底 | 候选不足时取最近 200 篇兜底，结果正常不报错 |
| E-12 | 同一内容重复上传 | 相似度 100%、距离 0，触发预警且不产生自身匹配 |

---

## 7. 验收通过标准

- [ ] `mvn clean test` 19 项全部通过；
- [ ] `npm run build` 成功；
- [ ] 启动后 15 篇种子文档全部建立索引，3 组相似案例距离分别为约 0、6、2，其余两两不预警；
- [ ] 文档上传、在线录入、编辑、删除、提审、审核、知识库同步全流程可用；
- [ ] 相似文档触发预警且 Top-K 相似文档、正文对比、Excel 导出正确；
- [ ] `eng01`/`lead01`/`admin` 权限隔离符合设计文档角色矩阵；
- [ ] 浏览器演示 3 分钟内无 500、无控制台红字、无卡死。

---

## 8. 测试记录模板

| 用例编号 | 测试日期 | 测试账号 | 操作/输入 | 实际结果 | 是否通过 | 备注（截图/日志） |
| :--- | :--- | :--- | :--- | :--- | :---: | :--- |
| T-DOC-01 |  | eng01 | 新建在线文档 |  |  |  |
| T-PLAG-01 |  | eng01 | 上传近似历史文档 |  |  |  |
| T-AUDIT-06 |  | lead01 | 审核通过并同步知识库 |  |  |  |
| T-EXP-01 |  | eng01 | 导出查重 Excel |  |  |  |
| T-INT-02 |  | eng01 | 工作台近似文档查重 |  |  |  |

> 建议截图留存：工作台预警卡片、查重左右对比、文档审核通过并同步知识库、Excel 报表、权限 403 提示，用于课程设计报告“测试章节”。
