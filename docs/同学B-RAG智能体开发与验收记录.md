# 同学 B（RAG 检索增强 + 网络安全运维智能体）分阶段开发与验收记录

> **负责分支**：`feat/rag-b`（已完成全量验收并合并至 `main`）  
> **负责模块**：`common/`、`system/`、`rag/`、`ticket/` 后端模块 + `sql/seed_kb_rag.sql` + 前端工作台/知识问答/知识切片/风险工单/系统管理 5 个视图  
> **协作边界**：严格遵守接口冻结与目录隔离原则，未侵占同学 A（`vision/`、`asset/`、`dashboard/`、`ops-vision-service/`）与同学 C（`doc/`、`plagiarism/`）核心业务代码，仅顺手修复了公共骨架实体 `OpsSimhashIndex` 中 `bucket_1`–`bucket_4` 的 MyBatis-Plus 列名映射缺陷以保障三引擎联调零报错。

---

## 一、分阶段推进里程碑（对标课程设计 10 天排期）

| 阶段 | 对标周期 | 核心交付内容 | 对应提交 | 状态 |
| :--- | :--- | :--- | :--- | :---: |
| **阶段 1：公共底座与 RBAC 系统管理** | Day 1–2 | 启用 MyBatis-Plus 物理分页上限保护、升级 `OperLogAspect` 支持敏感口令自动脱敏与登录人自动回填、补齐 `SystemController` 用户/角色菜单树/字典 CRUD 与分页审计日志、支持个人密码自助修改 | `feat(system): ...` | ✅ 已完成 |
| **阶段 2：安全知识库语料与混合检索** | Day 3–4 | 编写幂等知识库语料 `sql/seed_kb_rag.sql` 与冷启动自动预置服务 `KnowledgeSeedService`（15 条高质量 SOP/漏洞/等保 2.0 切片，100% 覆盖全部 6 类设备型号）；升级 `HybridRagService` 为线程安全内存向量缓存（`ConcurrentHashMap`）、段落/句子边界感知重叠切片、MySQL `ngram` + 内存余弦 + 高信号词法补全 + RRF 融合排序 + 设备型号加权；新增文件上传入库（`.md/.txt/.docx/.pdf`）、切片编辑/启停、向量重建与实时检索调测接口 | `feat(rag): ...` | ✅ 已完成 |
| **阶段 3：运维智能体编排与工单闭环** | Day 5–6 | 升级 `LlmStreamClient` 兼容多样 OpenAI 兼容 Endpoint 并在外部大模型不可达/异常时优雅降级为本地 RAG 依据驱动演示流；修复 `AnalysisOrchestratorService` 风险等级标题行精准解析与摘要提取、增加会话归属权校验、多轮追问上下文继承、历史分析任务回溯（`/api/analysis/tasks`）及引擎运行态查询；升级 `TicketController` 严格状态机校验（`0→1→2→3`）、富详情与工单汇总统计 | `feat(agent): ...` | ✅ 已完成 |
| **阶段 4：前端 5 大核心业务界面完善** | Day 7–8 | 升级 `Workbench.vue`（历史任务回溯抽屉、引擎运行态徽标、可点击引用出处详情、流式中止与演示样例）、`RagChat.vue`（设备型号定向检索、4 个快捷提问、引用详情、会话删除与自动滚动）、`ChunkManage.vue`（4 指标概览条、文本/文件双导入、编辑启停、RRF 混合检索实时调测抽屉）、`TicketList.vue`（状态统计条、真实用户下拉分派、Markdown 建议详情抽屉）、`SystemHub.vue`（用户/角色菜单树/字典 CRUD 与脱敏审计日志分页）；同步修复 `MainLayout.vue` 移动端抽屉导航与全站抽屉响应式宽度 | `feat(frontend): ...` | ✅ 已完成 |
| **阶段 5：单测、在线全链路与浏览器验收** | Day 9–10 | 新增 `RagAndTicketUnitTest`（6 项核心单测）并通过全部 7 项 JUnit 5 测试；实机运行 Spring Boot + MySQL + 外部大模型 API 完成 7 步全角色 E2E 与 SSE 验收；完成桌面端（1440×900）与移动端（390×844）浏览器视觉与交互复测；推送 `feat/rag-b` 并合并至 `main` | `test(rag): ...` | ✅ 已完成 |

---

## 二、新增 / 升级核心接口清单（向下兼容《详细设计文档》）

| 模块 | 方法与路径 | 说明 | 权限要求 |
| :--- | :--- | :--- | :--- |
| **联合分析** | `GET /api/analysis/tasks` | 查询历史联合分析任务（工程师看本人，主管/管理员看全局） | 登录用户 |
| **联合分析** | `GET /api/analysis/tasks/{taskId}` | 恢复指定任务的阶段一查重/识图结果、阶段二研判与追问记录 | 本人或主管/管理员 |
| **智能体** | `GET /api/agent/status` | 返回大模型与向量引擎运行模式（不暴露任何密钥） | 登录用户 |
| **智能体** | `DELETE /api/agent/sessions/{id}` | 删除本人历史会话及关联消息 | 本人或主管/管理员 |
| **知识库** | `GET /api/kb/stats` | 返回总切片数、启用数、向量缓存覆盖数、覆盖设备型号数 | 登录用户 |
| **知识库** | `GET /api/kb/search-test` | 实时调测混合检索 RRF 融合打分、BM25 排名与余弦相似度 | 登录用户 |
| **知识库** | `POST /api/kb/import-file` | 上传 `.md`/`.txt`/`.docx`/`.pdf` 自动提纯并滑动窗口切片入库 | `ADMIN` / `OPS_LEAD` |
| **知识库** | `PUT /api/kb/chunks/{id}` / `POST /api/kb/reindex` | 编辑/启停知识切片并同步内存缓存；批量补全向量索引 | `ADMIN` / `OPS_LEAD` |
| **风险工单** | `GET /api/tickets/stats` / `GET /api/tickets/{id}` | 工单各状态汇总统计；查看工单富详情（含台账、文档、人员姓名、AI 建议） | 登录用户 |
| **系统管理** | `POST/PUT /api/system/users`、`PUT /api/system/roles/{id}/menus`、`POST/PUT/DELETE /api/system/dicts` | 完整 RBAC 用户、角色菜单权限树与数据字典维护 | `ADMIN` |
| **个人安全** | `PUT /api/auth/password` | 当前登录用户校验原密码后自助改密 | 登录用户 |

---

## 三、自动化与实机验收结果汇总

1. **后端编译与单元测试**：`mvn -B test` 与 `mvn -B -DskipTests package` 全部 `BUILD SUCCESS`（`OpsGuardCoreTest` + `RagAndTicketUnitTest` 共 7 项测试 0 失败 0 错误）。
2. **前端生产构建**：`npm run build` 成功构建（2,259+ 模块，0 报错）。
3. **在线端到端全链路验收（Live MySQL 8 + Spring Boot 3 + 真实外部大模型流式接口）**：
   - 3 角色（`admin` / `lead01` / `eng01`）登录、动态菜单隔离及越权 403 拦截全部通过；
   - 15 条预置安全知识切片自动入库，物理分页与 `HW-S5735-L24T4S` 混合检索 Top-1 精准命中；
   - 阶段一提交 → 阶段二 SSE 流式研判（`meta`/`delta`/`done` 事件齐全，风险等级与摘要精准提取）→ 多轮追问 → 历史任务恢复全部通过；
   - 独立知识库问答定向检索 `CISCO-ISR4331` 精准引用 CVE-2023-20198 切片；
   - 风险处置工单 `0→1→2→3` 闭环及非法状态跳转 400 拦截、越权分派 403 拦截全部通过；
   - AOP 操作审计日志自动记录登录操作人且全库零明文口令泄露。
4. **浏览器视觉与响应式验收**：桌面端（`1440×900`）与移动端（`390×844`）全路由 0 控制台报错、0 失败请求、移动端抽屉侧栏与全站弹窗/抽屉无横向溢出。

---

## 四、给队友（同学 A / 同学 C）的联调提示

- **同学 A**：拉取最新 `main` 后，只需在 `ops-vision-service/inference.py` 填入 PyTorch 细粒度模型权重即可无缝接入阶段一；`kb_knowledge_chunk` 已按全部 6 个 `model_code` 预置好配套安全 SOP，识别成功后阶段二 RAG 会自动对同型号切片加权召回。
- **同学 C**：已一并修复 `OpsSimhashIndex` 中 `bucket_1`–`bucket_4` 的 `@TableField` 映射问题，拉取 `main` 后可直接专注优化分词器、TF-IDF 权重和演示用相似故障文档集。
