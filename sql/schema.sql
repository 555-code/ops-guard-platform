-- =============================================================================
-- 项目名称：基于 SpringBoot + Vue 的运维智能体查重与风险检索平台
-- 数据库名：ops_guard_db
-- 字符集  ：utf8mb4 / utf8mb4_0900_ai_ci (MySQL 8.0+)
-- 表数量  ：18 张核心业务与系统表（满足任务书 >= 8 张表要求）
-- 说明    ：为便于开发联调与测试数据灵活维护，采用逻辑外键 + 索引约束
-- =============================================================================

CREATE DATABASE IF NOT EXISTS `ops_guard_db`
  DEFAULT CHARACTER SET utf8mb4
  DEFAULT COLLATE utf8mb4_0900_ai_ci;

USE `ops_guard_db`;

SET NAMES utf8mb4;
SET FOREIGN_KEY_CHECKS = 0;

-- =============================================================================
-- 一、RBAC 权限与系统基础模块（7 张表 · 负责：同学 B）
-- =============================================================================

-- 1. 系统用户表
DROP TABLE IF EXISTS `sys_user`;
CREATE TABLE `sys_user` (
  `id`            BIGINT       NOT NULL AUTO_INCREMENT COMMENT '用户ID',
  `username`      VARCHAR(50)  NOT NULL COMMENT '登录账号（唯一）',
  `password_hash` VARCHAR(100) NOT NULL COMMENT 'BCrypt 加密密码',
  `real_name`     VARCHAR(50)  NOT NULL COMMENT '真实姓名',
  `dept_name`     VARCHAR(100) DEFAULT '基础运维部' COMMENT '所属部门',
  `email`         VARCHAR(100) DEFAULT NULL COMMENT '邮箱',
  `phone`         VARCHAR(20)  DEFAULT NULL COMMENT '手机号',
  `avatar`        VARCHAR(255) DEFAULT NULL COMMENT '头像URL',
  `status`        TINYINT      NOT NULL DEFAULT 1 COMMENT '状态：1-启用 0-禁用',
  `last_login_at` DATETIME     DEFAULT NULL COMMENT '最后登录时间',
  `created_at`    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at`    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_sys_user_username` (`username`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='系统用户表';

-- 2. 系统角色表
DROP TABLE IF EXISTS `sys_role`;
CREATE TABLE `sys_role` (
  `id`          BIGINT       NOT NULL AUTO_INCREMENT COMMENT '角色ID',
  `role_code`   VARCHAR(50)  NOT NULL COMMENT '角色编码：ADMIN / OPS_LEAD / OPS_ENGINEER',
  `role_name`   VARCHAR(50)  NOT NULL COMMENT '角色名称',
  `description` VARCHAR(255) DEFAULT NULL COMMENT '角色说明',
  `status`      TINYINT      NOT NULL DEFAULT 1 COMMENT '状态：1-启用 0-禁用',
  `created_at`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_sys_role_code` (`role_code`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='系统角色表';

-- 3. 菜单与按钮权限表
DROP TABLE IF EXISTS `sys_menu`;
CREATE TABLE `sys_menu` (
  `id`          BIGINT       NOT NULL AUTO_INCREMENT COMMENT '菜单ID',
  `parent_id`   BIGINT       NOT NULL DEFAULT 0 COMMENT '父菜单ID（0表示顶级）',
  `menu_name`   VARCHAR(50)  NOT NULL COMMENT '菜单/按钮名称',
  `menu_type`   CHAR(1)      NOT NULL COMMENT '类型：M-目录 C-菜单 F-按钮',
  `route_path`  VARCHAR(120) DEFAULT NULL COMMENT 'Vue 路由路径',
  `component`   VARCHAR(150) DEFAULT NULL COMMENT 'Vue 组件路径',
  `perm_code`   VARCHAR(100) DEFAULT NULL COMMENT '权限标识（如 doc:audit）',
  `icon`        VARCHAR(50)  DEFAULT NULL COMMENT '菜单图标',
  `sort_order`  INT          NOT NULL DEFAULT 0 COMMENT '排序号',
  `visible`     TINYINT      NOT NULL DEFAULT 1 COMMENT '是否显示：1-显示 0-隐藏',
  `created_at`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (`id`),
  KEY `idx_sys_menu_parent` (`parent_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='菜单与按钮权限表';

-- 4. 用户-角色关联表
DROP TABLE IF EXISTS `sys_user_role`;
CREATE TABLE `sys_user_role` (
  `user_id` BIGINT NOT NULL COMMENT '用户ID',
  `role_id` BIGINT NOT NULL COMMENT '角色ID',
  PRIMARY KEY (`user_id`, `role_id`),
  KEY `idx_ur_role_id` (`role_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='用户角色关联表';

-- 5. 角色-菜单关联表
DROP TABLE IF EXISTS `sys_role_menu`;
CREATE TABLE `sys_role_menu` (
  `role_id` BIGINT NOT NULL COMMENT '角色ID',
  `menu_id` BIGINT NOT NULL COMMENT '菜单ID',
  PRIMARY KEY (`role_id`, `menu_id`),
  KEY `idx_rm_menu_id` (`menu_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='角色菜单关联表';

-- 6. 数据字典表
DROP TABLE IF EXISTS `sys_dict`;
CREATE TABLE `sys_dict` (
  `id`          BIGINT       NOT NULL AUTO_INCREMENT COMMENT '字典ID',
  `dict_type`   VARCHAR(64)  NOT NULL COMMENT '字典类型编码（如 risk_level）',
  `dict_label`  VARCHAR(100) NOT NULL COMMENT '展示标签',
  `dict_value`  VARCHAR(100) NOT NULL COMMENT '字典值',
  `tag_style`   VARCHAR(30)  DEFAULT 'info' COMMENT '前端Tag样式：success/warning/danger/info',
  `sort_order`  INT          NOT NULL DEFAULT 0 COMMENT '排序',
  `status`      TINYINT      NOT NULL DEFAULT 1 COMMENT '状态：1-启用 0-禁用',
  `created_at`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_dict_type_val` (`dict_type`, `dict_value`),
  KEY `idx_dict_type` (`dict_type`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='系统数据字典表';

-- 7. AOP 操作审计日志表
DROP TABLE IF EXISTS `sys_oper_log`;
CREATE TABLE `sys_oper_log` (
  `id`              BIGINT       NOT NULL AUTO_INCREMENT COMMENT '日志ID',
  `user_id`         BIGINT       DEFAULT NULL COMMENT '操作人ID',
  `username`        VARCHAR(50)  DEFAULT NULL COMMENT '操作人账号',
  `module_name`     VARCHAR(60)  NOT NULL COMMENT '功能模块',
  `action_desc`     VARCHAR(120) NOT NULL COMMENT '操作描述',
  `request_method`  VARCHAR(10)  DEFAULT NULL COMMENT 'HTTP方法',
  `request_uri`     VARCHAR(255) DEFAULT NULL COMMENT '请求URI',
  `request_params`  TEXT         DEFAULT NULL COMMENT '脱敏后的请求参数',
  `client_ip`       VARCHAR(64)  DEFAULT NULL COMMENT '客户端IP',
  `status`          TINYINT      NOT NULL DEFAULT 1 COMMENT '执行状态：1-成功 0-失败',
  `error_msg`       VARCHAR(500) DEFAULT NULL COMMENT '异常摘要',
  `cost_ms`         INT          DEFAULT 0 COMMENT '耗时(ms)',
  `created_at`      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '操作时间',
  PRIMARY KEY (`id`),
  KEY `idx_oper_log_user` (`user_id`),
  KEY `idx_oper_log_time` (`created_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='AOP操作审计日志表';

-- =============================================================================
-- 二、运维设备台账与文档核心模块（3 张表 · 负责：同学 A / 同学 C）
-- =============================================================================

-- 8. 运维设备台账表（同学 A 负责，model_code 与 Python 分类标签严格对应）
DROP TABLE IF EXISTS `ops_asset`;
CREATE TABLE `ops_asset` (
  `id`               BIGINT       NOT NULL AUTO_INCREMENT COMMENT '台账ID',
  `asset_code`       VARCHAR(64)  NOT NULL COMMENT '资产编号（如 NET-SW-001）',
  `asset_name`       VARCHAR(120) NOT NULL COMMENT '设备名称',
  `device_type`      VARCHAR(50)  NOT NULL COMMENT '设备大类：SWITCH/ROUTER/FIREWALL/SERVER',
  `vendor`           VARCHAR(64)  NOT NULL COMMENT '设备厂商（华为/H3C/思科/Dell/深信服）',
  `model_code`       VARCHAR(80)  NOT NULL COMMENT '细粒度型号编码（与Python分类输出严格一致）',
  `model_name`       VARCHAR(150) NOT NULL COMMENT '设备完整型号名称',
  `ip_address`       VARCHAR(64)  DEFAULT NULL COMMENT '管理IP地址',
  `location`         VARCHAR(150) DEFAULT NULL COMMENT '所在机房与机柜位置',
  `firmware_version` VARCHAR(100) DEFAULT NULL COMMENT '当前固件/OS版本',
  `known_risks`      TEXT         DEFAULT NULL COMMENT '已知历史漏洞/脆弱点摘要（供RAG研判参考）',
  `sop_summary`      TEXT         DEFAULT NULL COMMENT '常规巡检与应急处置要点',
  `status`           TINYINT      NOT NULL DEFAULT 1 COMMENT '运行状态：1-在线 2-维护中 0-已下线',
  `owner_id`         BIGINT       DEFAULT NULL COMMENT '责任运维人员ID',
  `created_at`       DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at`       DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_asset_code` (`asset_code`),
  KEY `idx_asset_model_code` (`model_code`),
  KEY `idx_asset_type` (`device_type`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='运维设备台账表';

-- 9. 树形文档目录表（同学 C 负责）
DROP TABLE IF EXISTS `ops_doc_category`;
CREATE TABLE `ops_doc_category` (
  `id`            BIGINT       NOT NULL AUTO_INCREMENT COMMENT '目录ID',
  `parent_id`     BIGINT       NOT NULL DEFAULT 0 COMMENT '父目录ID（0为顶级）',
  `category_name` VARCHAR(80)  NOT NULL COMMENT '目录名称',
  `sort_order`    INT          NOT NULL DEFAULT 0 COMMENT '排序号',
  `description`   VARCHAR(255) DEFAULT NULL COMMENT '目录说明',
  `created_at`    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (`id`),
  KEY `idx_doc_cat_parent` (`parent_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='树形运维文档目录表';

-- 10. 运维文档与巡检记录表（同学 C 负责）
DROP TABLE IF EXISTS `ops_document`;
CREATE TABLE `ops_document` (
  `id`            BIGINT       NOT NULL AUTO_INCREMENT COMMENT '文档ID',
  `title`         VARCHAR(200) NOT NULL COMMENT '文档/巡检记录标题',
  `category_id`   BIGINT       NOT NULL COMMENT '所属目录ID',
  `source_type`   VARCHAR(20)  NOT NULL COMMENT '录入方式：UPLOAD-文件上传 / MANUAL-在线录入',
  `file_name`     VARCHAR(255) DEFAULT NULL COMMENT '原始文件名',
  `file_type`     VARCHAR(20)  DEFAULT NULL COMMENT '文件后缀：docx/pdf/md/txt',
  `file_path`     VARCHAR(300) DEFAULT NULL COMMENT '本地磁盘相对存储路径',
  `plain_content` LONGTEXT     NOT NULL COMMENT '提取或录入的纯文本正文（查重与RAG输入源）',
  `word_count`    INT          NOT NULL DEFAULT 0 COMMENT '正文字数统计',
  `audit_status`  TINYINT      NOT NULL DEFAULT 0 COMMENT '审核状态：0-草稿 1-待审核 2-已发布 3-已驳回',
  `auditor_id`    BIGINT       DEFAULT NULL COMMENT '审核主管ID',
  `audit_remark`  VARCHAR(500) DEFAULT NULL COMMENT '审核意见',
  `audited_at`    DATETIME     DEFAULT NULL COMMENT '审核时间',
  `synced_to_kb`  TINYINT      NOT NULL DEFAULT 0 COMMENT '是否已切片同步至安全知识库：1-是 0-否',
  `creator_id`    BIGINT       NOT NULL COMMENT '创建人ID',
  `created_at`    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at`    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  KEY `idx_doc_category` (`category_id`),
  KEY `idx_doc_creator` (`creator_id`),
  KEY `idx_doc_audit_status` (`audit_status`),
  KEY `idx_doc_created` (`created_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='运维文档与巡检记录表';

-- =============================================================================
-- 三、三大智能引擎与业务闭环模块（8 张表）
-- =============================================================================

-- 11. 联合分析主任务表（同学 B 编排，串联三模块）
DROP TABLE IF EXISTS `ops_analysis_task`;
CREATE TABLE `ops_analysis_task` (
  `id`                BIGINT       NOT NULL AUTO_INCREMENT COMMENT '联合分析任务ID',
  `doc_id`            BIGINT       NOT NULL COMMENT '关联运维文档ID',
  `creator_id`        BIGINT       NOT NULL COMMENT '发起人ID',
  `plagiarism_status` VARCHAR(20)  NOT NULL DEFAULT 'PENDING' COMMENT '查重状态：PENDING/SUCCESS/FAILED',
  `vision_status`     VARCHAR(20)  NOT NULL DEFAULT 'PENDING' COMMENT '图像识别状态：PENDING/SUCCESS/LOW_CONFIDENCE/CONFIRMED/DEGRADED/SKIPPED',
  `agent_status`      VARCHAR(20)  NOT NULL DEFAULT 'PENDING' COMMENT '智能体研判状态：PENDING/STREAMING/SUCCESS/FAILED',
  `overall_risk`      VARCHAR(20)  DEFAULT NULL COMMENT '最终研判风险等级：LOW/MEDIUM/HIGH/CRITICAL',
  `created_at`        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '任务创建时间',
  `updated_at`        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  KEY `idx_task_doc` (`doc_id`),
  KEY `idx_task_creator` (`creator_id`),
  KEY `idx_task_risk` (`overall_risk`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='联合分析主任务表';

-- 12. SimHash 指纹与 LSH 分段桶索引表（同学 C 负责）
DROP TABLE IF EXISTS `ops_simhash_index`;
CREATE TABLE `ops_simhash_index` (
  `id`           BIGINT            NOT NULL AUTO_INCREMENT COMMENT '索引ID',
  `doc_id`       BIGINT            NOT NULL COMMENT '关联文档ID（唯一）',
  `simhash_val`  BIGINT UNSIGNED   NOT NULL COMMENT '64位无符号SimHash指纹值（供位运算）',
  `simhash_hex`  CHAR(16)          NOT NULL COMMENT '16位十六进制指纹（供前端无精度丢失展示）',
  `bucket_1`     SMALLINT UNSIGNED NOT NULL COMMENT 'LSH第1段桶（bits 63..48）',
  `bucket_2`     SMALLINT UNSIGNED NOT NULL COMMENT 'LSH第2段桶（bits 47..32）',
  `bucket_3`     SMALLINT UNSIGNED NOT NULL COMMENT 'LSH第3段桶（bits 31..16）',
  `bucket_4`     SMALLINT UNSIGNED NOT NULL COMMENT 'LSH第4段桶（bits 15..0）',
  `token_count`  INT               NOT NULL DEFAULT 0 COMMENT '有效特征词数量',
  `created_at`   DATETIME          NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '索引构建时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_simhash_doc` (`doc_id`),
  KEY `idx_lsh_bucket_1` (`bucket_1`),
  KEY `idx_lsh_bucket_2` (`bucket_2`),
  KEY `idx_lsh_bucket_3` (`bucket_3`),
  KEY `idx_lsh_bucket_4` (`bucket_4`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='文档SimHash指纹与4段LSH分桶索引表';

-- 13. 文档查重记录表（同学 C 负责）
DROP TABLE IF EXISTS `ops_plagiarism_record`;
CREATE TABLE `ops_plagiarism_record` (
  `id`                    BIGINT        NOT NULL AUTO_INCREMENT COMMENT '查重记录ID',
  `task_id`               BIGINT        DEFAULT NULL COMMENT '关联联合分析任务ID',
  `doc_id`                BIGINT        NOT NULL COMMENT '被检文档ID',
  `simhash_hex`           CHAR(16)      NOT NULL COMMENT '被检文档SimHash十六进制',
  `candidate_count`       INT           NOT NULL DEFAULT 0 COMMENT 'LSH召回候选文档数',
  `min_hamming_distance`  INT           NOT NULL DEFAULT 64 COMMENT '最小海明距离（0-64）',
  `max_similarity`        DECIMAL(5,2)  NOT NULL DEFAULT 0.00 COMMENT '最高文本相似度百分比（0.00-100.00）',
  `is_duplicate_alert`    TINYINT       NOT NULL DEFAULT 0 COMMENT '是否触发查重预警（默认海明距离<=12）：1-是 0-否',
  `matched_docs_json`     JSON          DEFAULT NULL COMMENT 'Top-K相似历史文档列表JSON（含docId/title/hammingDistance/similarity/summary）',
  `cost_ms`               INT           NOT NULL DEFAULT 0 COMMENT '查重计算耗时(ms)',
  `created_at`            DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '查重时间',
  PRIMARY KEY (`id`),
  KEY `idx_plag_task` (`task_id`),
  KEY `idx_plag_doc` (`doc_id`),
  KEY `idx_plag_alert` (`is_duplicate_alert`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='文档查重报告记录表';

-- 14. 运维设备图像细粒度分类记录表（同学 A 负责）
DROP TABLE IF EXISTS `ops_image_recognition`;
CREATE TABLE `ops_image_recognition` (
  `id`                   BIGINT       NOT NULL AUTO_INCREMENT COMMENT '识别记录ID',
  `task_id`              BIGINT       NOT NULL COMMENT '关联联合分析任务ID',
  `doc_id`               BIGINT       NOT NULL COMMENT '关联文档ID',
  `image_path`           VARCHAR(300) NOT NULL COMMENT '上传设备照片本地相对路径',
  `predicted_model_code` VARCHAR(80)  DEFAULT NULL COMMENT 'Python模型Top-1预测型号编码',
  `predicted_model_name` VARCHAR(150) DEFAULT NULL COMMENT 'Python模型Top-1预测型号名称',
  `confidence`           DECIMAL(5,4) DEFAULT NULL COMMENT 'Top-1置信度（0.0000-1.0000）',
  `top_k_json`           JSON         DEFAULT NULL COMMENT 'Top-3预测候选列表JSON',
  `final_model_code`     VARCHAR(80)  DEFAULT NULL COMMENT '最终确认设备型号编码（供阶段二RAG使用）',
  `matched_asset_id`     BIGINT       DEFAULT NULL COMMENT '匹配到的ops_asset台账ID',
  `status`               VARCHAR(20)  NOT NULL DEFAULT 'SUCCESS' COMMENT '状态：SUCCESS/LOW_CONFIDENCE/CONFIRMED/DEGRADED',
  `is_manual_corrected`  TINYINT      NOT NULL DEFAULT 0 COMMENT '是否经过人工修正/降级补选：1-是 0-否',
  `correct_remark`       VARCHAR(255) DEFAULT NULL COMMENT '人工修正备注',
  `inference_ms`         INT          DEFAULT 0 COMMENT 'Python推理耗时(ms)',
  `created_at`           DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '识别时间',
  `updated_at`           DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_vision_task` (`task_id`),
  KEY `idx_vision_asset` (`matched_asset_id`),
  KEY `idx_vision_final_model` (`final_model_code`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='设备细粒度图像分类记录表';

-- 15. 安全知识库文档切片表（同学 B 负责 · 支持 MySQL ngram 全文 + JSON 向量混合检索）
DROP TABLE IF EXISTS `kb_knowledge_chunk`;
CREATE TABLE `kb_knowledge_chunk` (
  `id`               BIGINT       NOT NULL AUTO_INCREMENT COMMENT '切片ID',
  `source_doc_id`    BIGINT       DEFAULT NULL COMMENT '来源ops_document ID（独立导入的知识文档可为NULL）',
  `source_title`     VARCHAR(200) NOT NULL COMMENT '来源知识文档标题',
  `knowledge_type`   VARCHAR(50)  NOT NULL DEFAULT 'SOP' COMMENT '知识分类：SOP/VULNERABILITY/SECURITY_POLICY/CASE',
  `device_model_tag` VARCHAR(80)  DEFAULT NULL COMMENT '关联设备型号编码标签（可选，用于加权检索）',
  `chunk_index`      INT          NOT NULL DEFAULT 0 COMMENT '切片序号',
  `chunk_title`      VARCHAR(200) DEFAULT NULL COMMENT '切片小标题',
  `chunk_content`    TEXT         NOT NULL COMMENT '切片正文内容（建议400-600字）',
  `embedding_model`  VARCHAR(80)  DEFAULT NULL COMMENT '生成向量所用的Embedding模型名',
  `embedding_json`   LONGTEXT     DEFAULT NULL COMMENT '浮点向量数组JSON（如 [0.012, -0.034, ...]），启动加载至内存算余弦相似度',
  `enabled`          TINYINT      NOT NULL DEFAULT 1 COMMENT '是否启用参与检索：1-启用 0-停用',
  `creator_id`       BIGINT       DEFAULT NULL COMMENT '录入人ID',
  `created_at`       DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '入库时间',
  PRIMARY KEY (`id`),
  KEY `idx_kb_source_doc` (`source_doc_id`),
  KEY `idx_kb_model_tag` (`device_model_tag`),
  KEY `idx_kb_enabled` (`enabled`),
  FULLTEXT KEY `ft_kb_chunk_ngram` (`chunk_title`, `chunk_content`) WITH PARSER ngram
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='安全知识库切片与向量存储表';

-- 16. RAG 运维智能体会话表（同学 B 负责）
DROP TABLE IF EXISTS `ops_agent_session`;
CREATE TABLE `ops_agent_session` (
  `id`                BIGINT       NOT NULL AUTO_INCREMENT COMMENT '会话ID',
  `session_type`      VARCHAR(20)  NOT NULL COMMENT '会话类型：ANALYSIS-联合风险研判 / KB_QA-独立知识库问答',
  `task_id`           BIGINT       DEFAULT NULL COMMENT '关联联合分析任务ID（仅ANALYSIS类型有值）',
  `user_id`           BIGINT       NOT NULL COMMENT '发起用户ID',
  `session_title`     VARCHAR(200) NOT NULL COMMENT '会话标题',
  `risk_level`        VARCHAR(20)  DEFAULT NULL COMMENT '结构化研判风险等级：LOW/MEDIUM/HIGH/CRITICAL',
  `risk_summary`      VARCHAR(500) DEFAULT NULL COMMENT '结构化风险核心结论摘要',
  `disposal_plan`     LONGTEXT     DEFAULT NULL COMMENT '结构化完整处置建议（Markdown）',
  `cited_chunks_json` JSON         DEFAULT NULL COMMENT '首次研判引用的知识库切片与相似文档JSON',
  `created_at`        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at`        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  KEY `idx_session_task` (`task_id`),
  KEY `idx_session_user` (`user_id`),
  KEY `idx_session_type` (`session_type`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='RAG运维智能体会话与研判主表';

-- 17. RAG 智能体多轮追问消息表（同学 B 负责）
DROP TABLE IF EXISTS `ops_agent_message`;
CREATE TABLE `ops_agent_message` (
  `id`                BIGINT      NOT NULL AUTO_INCREMENT COMMENT '消息ID',
  `session_id`        BIGINT      NOT NULL COMMENT '所属会话ID',
  `role`              VARCHAR(20) NOT NULL COMMENT '角色：USER / ASSISTANT',
  `content`           LONGTEXT    NOT NULL COMMENT '消息内容（Markdown）',
  `cited_chunks_json` JSON        DEFAULT NULL COMMENT '本轮回答引用的知识库切片JSON',
  `token_usage`       INT         DEFAULT 0 COMMENT '本轮估算/返回Token消耗',
  `created_at`        DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '发送时间',
  PRIMARY KEY (`id`),
  KEY `idx_msg_session` (`session_id`, `created_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='RAG运维智能体多轮对话消息表';

-- 18. 运维风险处置工单表（同学 B 负责）
DROP TABLE IF EXISTS `ops_risk_ticket`;
CREATE TABLE `ops_risk_ticket` (
  `id`                 BIGINT       NOT NULL AUTO_INCREMENT COMMENT '工单ID',
  `ticket_no`          VARCHAR(40)  NOT NULL COMMENT '工单编号（如 TK-20261228-0001）',
  `title`              VARCHAR(200) NOT NULL COMMENT '风险工单标题',
  `session_id`         BIGINT       DEFAULT NULL COMMENT '来源智能体研判会话ID',
  `doc_id`             BIGINT       DEFAULT NULL COMMENT '关联巡检文档ID',
  `asset_id`           BIGINT       DEFAULT NULL COMMENT '关联受影响设备台账ID',
  `risk_level`         VARCHAR(20)  NOT NULL DEFAULT 'MEDIUM' COMMENT '风险等级：LOW/MEDIUM/HIGH/CRITICAL',
  `risk_description`   TEXT         NOT NULL COMMENT '风险描述与依据',
  `ai_suggestion`      TEXT         DEFAULT NULL COMMENT '智能体生成的处置建议',
  `ticket_status`      TINYINT      NOT NULL DEFAULT 0 COMMENT '状态：0-待分派 1-处理中 2-待验收 3-已关闭',
  `creator_id`         BIGINT       NOT NULL COMMENT '提单人ID',
  `assignee_id`        BIGINT       DEFAULT NULL COMMENT '被指派处理工程师ID',
  `handle_result`      TEXT         DEFAULT NULL COMMENT '工程师填写的处置过程与结果',
  `verifier_id`        BIGINT       DEFAULT NULL COMMENT '验收主管ID',
  `verify_remark`      VARCHAR(500) DEFAULT NULL COMMENT '验收意见',
  `closed_at`          DATETIME     DEFAULT NULL COMMENT '闭环关闭时间',
  `created_at`         DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at`         DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_ticket_no` (`ticket_no`),
  KEY `idx_ticket_status` (`ticket_status`),
  KEY `idx_ticket_assignee` (`assignee_id`),
  KEY `idx_ticket_asset` (`asset_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='运维风险处置工单表';

-- =============================================================================
-- 四、初始化种子数据（角色 / 账号 / 菜单 / 字典 / 设备台账 / 文档目录）
-- =============================================================================

-- 1. 初始化 3 个角色
INSERT INTO `sys_role` (`id`, `role_code`, `role_name`, `description`) VALUES
(1, 'ADMIN',        '系统管理员', '负责用户、角色、菜单权限、数据字典与操作审计日志管理'),
(2, 'OPS_LEAD',     '运维主管',   '负责文档审核发布、风险处置单分派验收、设备台账与安全知识库维护'),
(3, 'OPS_ENGINEER', '运维工程师', '负责上传巡检文档与设备照片、触发联合分析、智能体追问、执行风险处置单与知识库问答');

-- 2. 初始化 3 个测试账号
-- 说明：以下 password_hash 为占位 BCrypt 哈希，项目启动时请通过 DataInitializer 使用 BCryptPasswordEncoder
-- 统一初始化默认演示密码（如本地测试口令），切勿在生产环境使用默认口令。
INSERT INTO `sys_user` (`id`, `username`, `password_hash`, `real_name`, `dept_name`, `email`, `status`) VALUES
(1, 'admin',  '$2a$10$REPLACE_WITH_BCRYPT_HASH_ON_BOOT_ADMIN_00000000000000', '系统管理员', '信息安全中心', 'admin@opsguard.local', 1),
(2, 'lead01', '$2a$10$REPLACE_WITH_BCRYPT_HASH_ON_BOOT_LEAD01_0000000000000', '张主管',     '网络运维部',   'lead01@opsguard.local', 1),
(3, 'eng01',  '$2a$10$REPLACE_WITH_BCRYPT_HASH_ON_BOOT_ENG01_00000000000000', '李工',       '网络运维部',   'eng01@opsguard.local', 1);

INSERT INTO `sys_user_role` (`user_id`, `role_id`) VALUES
(1, 1),
(2, 2),
(3, 3);

-- 3. 初始化主菜单树
INSERT INTO `sys_menu` (`id`, `parent_id`, `menu_name`, `menu_type`, `route_path`, `component`, `perm_code`, `icon`, `sort_order`) VALUES
(1,  0, '运维态势大屏',   'C', '/dashboard',       'dashboard/Index',      'dashboard:view',  'DataBoard',      1),
(2,  0, '智能分析工作台', 'C', '/analysis',        'analysis/Workbench',   'analysis:run',    'Cpu',            2),
(3,  0, '运维文档中心',   'M', '/doc',             NULL,                   NULL,              'Document',       3),
(4,  3, '文档与目录管理', 'C', '/doc/list',        'doc/DocList',          'doc:view',        'FolderOpened',   1),
(5,  3, '查重报告记录',   'C', '/doc/plagiarism',  'doc/PlagiarismList',   'plagiarism:view', 'DocumentCopy',   2),
(6,  3, '文档审核中心',   'C', '/doc/audit',       'doc/AuditCenter',      'doc:audit',       'Stamp',          3),
(7,  0, '运维设备台账',   'C', '/asset',           'asset/AssetList',      'asset:view',      'Monitor',        4),
(8,  0, '安全知识库',     'M', '/kb',              NULL,                   NULL,              'Reading',        5),
(9,  8, '智能体知识问答', 'C', '/kb/qa',           'kb/RagChat',           'kb:qa',           'ChatDotRound',   1),
(10, 8, '知识切片管理',   'C', '/kb/chunks',       'kb/ChunkManage',       'kb:manage',       'Files',          2),
(11, 0, '风险处置工单',   'C', '/ticket',          'ticket/TicketList',    'ticket:view',     'Tickets',        6),
(12, 0, '系统管理',       'M', '/system',          NULL,                   NULL,              'Setting',        7),
(13, 12,'用户管理',       'C', '/system/user',     'system/UserManage',    'sys:user',        'User',           1),
(14, 12,'角色与菜单',     'C', '/system/role',     'system/RoleManage',    'sys:role',        'Lock',           2),
(15, 12,'数据字典',       'C', '/system/dict',     'system/DictManage',    'sys:dict',        'CollectionTag',  3),
(16, 12,'操作审计日志',   'C', '/system/log',      'system/OperLog',       'sys:log',         'List',           4);

-- 角色菜单授权：ADMIN 拥有全部菜单
INSERT INTO `sys_role_menu` (`role_id`, `menu_id`)
SELECT 1, `id` FROM `sys_menu`;

-- OPS_LEAD（运维主管）：除系统管理外全部业务菜单
INSERT INTO `sys_role_menu` (`role_id`, `menu_id`) VALUES
(2,1),(2,2),(2,3),(2,4),(2,5),(2,6),(2,7),(2,8),(2,9),(2,10),(2,11);

-- OPS_ENGINEER（运维工程师）：大屏、工作台、文档与查重、设备台账(只读)、知识问答、风险工单
INSERT INTO `sys_role_menu` (`role_id`, `menu_id`) VALUES
(3,1),(3,2),(3,3),(3,4),(3,5),(3,7),(3,8),(3,9),(3,11);

-- 4. 初始化数据字典
INSERT INTO `sys_dict` (`dict_type`, `dict_label`, `dict_value`, `tag_style`, `sort_order`) VALUES
('risk_level', '低危',   'LOW',      'success', 1),
('risk_level', '中危',   'MEDIUM',   'warning', 2),
('risk_level', '高危',   'HIGH',     'danger',  3),
('risk_level', '严重',   'CRITICAL', 'danger',  4),
('device_type','交换机', 'SWITCH',   'primary', 1),
('device_type','路由器', 'ROUTER',   'success', 2),
('device_type','防火墙', 'FIREWALL', 'warning', 3),
('device_type','服务器', 'SERVER',   'info',    4),
('ticket_status','待分派','0',       'info',    1),
('ticket_status','处理中','1',       'warning', 2),
('ticket_status','待验收','2',       'primary', 3),
('ticket_status','已关闭','3',       'success', 4);

-- 5. 初始化树形文档目录
INSERT INTO `ops_doc_category` (`id`, `parent_id`, `category_name`, `sort_order`, `description`) VALUES
(1, 0, '日常巡检记录', 1, '机房与网络设备例行巡检日志'),
(2, 0, '故障排查与复盘', 2, '历史网络中断、性能瓶颈及安全事件复盘报告'),
(3, 0, '安全加固与基线', 3, '等保合规配置与设备安全基线规范'),
(4, 2, '交换路由故障', 1, '二三层环路、BGP/OSPF路由震荡等故障案例'),
(5, 2, '安全攻击处置', 2, 'DDoS、暴力破解、异常端口扫描等安全事件复盘');

-- 6. 初始化 6 条典型运维设备台账（同学 A 的 Python labels.json 请与 model_code 严格对齐）
INSERT INTO `ops_asset`
(`asset_code`, `asset_name`, `device_type`, `vendor`, `model_code`, `model_name`, `ip_address`, `location`, `firmware_version`, `known_risks`, `sop_summary`, `owner_id`)
VALUES
('NET-SW-001', '核心接入交换机-3F-A01', 'SWITCH',   '华为',   'HW-S5735-L24T4S', '华为 CloudEngine S5735-L24T4S 交换机', '10.10.1.11', '综合楼南310机柜A-U12', 'V200R022C00', '需防范接入层STP环路引发广播风暴；禁用Telnet及默认弱口令', '检查 display cpu-usage、display stp brief 及接口错包计数', 3),
('NET-SW-002', '汇聚交换机-3F-A02',     'SWITCH',   '新华三', 'H3C-S5560X-30C',  '新华三 H3C S5560X-30C 三层交换机',     '10.10.1.12', '综合楼南310机柜A-U14', 'R6526P03',    '光模块衰减告警频发；SNMPv2c 团体字需限制ACL白名单',       '检查 display transceiver diagnosis interface 及日志缓冲', 3),
('NET-RT-001', '出口边界路由器-B01',    'ROUTER',   '思科',   'CISCO-ISR4331',   '思科 ISR 4331 集成多业务路由器',       '10.10.0.1',  '核心机房机柜B-U06',    'IOS-XE 17.6', '关注 IOS-XE Web UI 历史CVE补丁状态；严禁公网暴露管理口',   '检查 show ip route summary、show logging 及 NAT 会话表', 2),
('SEC-FW-001', '互联网出口防火墙-F01',  'FIREWALL', '华为',   'HW-USG6555E',     '华为 HiSecEngine USG6555E 防火墙',     '10.10.0.2',  '核心机房机柜B-U08',    'V600R007C20', '会话表打满或策略命中过宽（Any-Any）风险；SSL VPN需开启MFA', '检查 display firewall session table 及威胁日志TOP源IP', 2),
('SEC-FW-002', '内网隔离防火墙-F02',    'FIREWALL', '深信服', 'SF-AF-1000',      '深信服下一代防火墙 AF-1000',           '10.10.0.3',  '核心机房机柜B-U10',    'AF8.0.65',    'IPS特征库过期会导致新型Web攻击漏报；需定期校验策略冗余',     '核查安全策略命中数、IPS拦截日志与CPU内存负载', 2),
('SRV-ND-001', '核心业务宿主机-S01',    'SERVER',   '戴尔',   'DELL-R740',       'Dell PowerEdge R740 机架式服务器',     '10.10.2.21', '核心机房机柜C-U20',    'iDRAC 5.10',  'RAID电池衰减与硬盘坏道预警；iDRAC带外管理口须独立VLAN隔离', '巡检 iDRAC 硬件健康灯、磁盘SMART状态与SSH登录审计日志', 3);

-- 7. 初始化 15 篇历史运维文档/巡检记录（同学 C 演示数据：含 3 组高相似案例，用于现场查重演示）
-- 说明：这里仅写入文档正文；应用启动时 SimHashIndexBootstrap 会自动为缺失索引的文档补齐 64 位 SimHash + 4×16 LSH 分桶索引。
INSERT INTO `ops_document`
(`title`, `category_id`, `source_type`, `plain_content`, `word_count`, `audit_status`, `synced_to_kb`, `creator_id`)
VALUES
('2026-10 核心交换机S5735端口风暴故障复盘', 4, 'MANUAL',
 '故障时间 2026-10-18 21:30，综合楼南310机柜A-U12 华为 CloudEngine S5735-L24T4S 交换机 CPU 利用率持续升高至 96%，业务网段出现大面积丢包。通过 display stp brief 排查发现接入层两台交换机之间因新上线网线形成二层环路，生成树收敛异常并引发广播风暴。处置过程：1. 登录核心交换机执行 display cpu-usage 与 display stp brief 确认环路端口；2. 在接入层交换机端口 GigabitEthernet0/0/12 配置 stp edged-port enable 并 shutdown 临时降级；3. 清理错误接线并恢复生成树，观察 CPU 回落至 18%；4. 补充接入端口环路检测配置 bpdu-protection 与 storm-control broadcast 阈值。复盘结论：新员工误接网线是根因，后续所有接入端口启用 BPDU 保护并纳入日常巡检。',
 CHAR_LENGTH('故障时间 2026-10-18 21:30，综合楼南310机柜A-U12 华为 CloudEngine S5735-L24T4S 交换机 CPU 利用率持续升高至 96%，业务网段出现大面积丢包。通过 display stp brief 排查发现接入层两台交换机之间因新上线网线形成二层环路，生成树收敛异常并引发广播风暴。处置过程：1. 登录核心交换机执行 display cpu-usage 与 display stp brief 确认环路端口；2. 在接入层交换机端口 GigabitEthernet0/0/12 配置 stp edged-port enable 并 shutdown 临时降级；3. 清理错误接线并恢复生成树，观察 CPU 回落至 18%；4. 补充接入端口环路检测配置 bpdu-protection 与 storm-control broadcast 阈值。复盘结论：新员工误接网线是根因，后续所有接入端口启用 BPDU 保护并纳入日常巡检。'), 2, 0, 2),
('2026-11 核心交换机S5735端口风暴复发复盘（相似案例）', 4, 'MANUAL',
 '故障时间 2026-10-19 21:35，综合楼南310机柜A-U12 华为 CloudEngine S5735-L24T4S 交换机 CPU 利用率持续升高至 95%，业务网段出现大面积丢包。通过 display stp brief 排查发现接入层两台交换机之间因新上线网线形成二层环路，生成树收敛异常并引发广播风暴。处置过程：1. 登录核心交换机执行 display cpu-usage 与 display stp brief 确认环路端口；2. 在接入层交换机端口 GigabitEthernet0/0/13 配置 stp edged-port enable 并 shutdown 临时降级；3. 清理错误接线并恢复生成树，观察 CPU 回落至 19%；4. 补充接入端口环路检测配置 bpdu-protection 与 storm-control broadcast 阈值。复盘结论：新员工误接网线是根因，后续所有接入端口启用 BPDU 保护并纳入日常巡检。',
 CHAR_LENGTH('故障时间 2026-10-19 21:35，综合楼南310机柜A-U12 华为 CloudEngine S5735-L24T4S 交换机 CPU 利用率持续升高至 95%，业务网段出现大面积丢包。通过 display stp brief 排查发现接入层两台交换机之间因新上线网线形成二层环路，生成树收敛异常并引发广播风暴。处置过程：1. 登录核心交换机执行 display cpu-usage 与 display stp brief 确认环路端口；2. 在接入层交换机端口 GigabitEthernet0/0/13 配置 stp edged-port enable 并 shutdown 临时降级；3. 清理错误接线并恢复生成树，观察 CPU 回落至 19%；4. 补充接入端口环路检测配置 bpdu-protection 与 storm-control broadcast 阈值。复盘结论：新员工误接网线是根因，后续所有接入端口启用 BPDU 保护并纳入日常巡检。'), 2, 0, 3),
('互联网出口防火墙会话表打满应急处置', 5, 'MANUAL',
 '2026-09-25 09:10 监控告警显示互联网出口华为 HiSecEngine USG6555E 防火墙会话数达到上限，新建连接失败导致门户网站访问超时。排查发现内网一台测试服务器感染扫描程序，对外发起大量 SYN 扫描，会话表被占满。处置步骤：1. 执行 display firewall session table 统计 TOP 源 IP，定位异常主机 10.10.6.88；2. 将该主机所在接入端口临时隔离并断网查杀；3. 清理异常会话并调整会话老化时间，确认会话数回落至正常区间；4. 收紧 Any-Any 宽松策略，配置源地址黑名单与连接数限制，开启 SSL VPN 多因素认证。复盘要求：会话表使用率达到 80% 立即预警，外联测试服务器必须经过审批并限制扫描工具。',
 CHAR_LENGTH('2026-09-25 09:10 监控告警显示互联网出口华为 HiSecEngine USG6555E 防火墙会话数达到上限，新建连接失败导致门户网站访问超时。排查发现内网一台测试服务器感染扫描程序，对外发起大量 SYN 扫描，会话表被占满。处置步骤：1. 执行 display firewall session table 统计 TOP 源 IP，定位异常主机 10.10.6.88；2. 将该主机所在接入端口临时隔离并断网查杀；3. 清理异常会话并调整会话老化时间，确认会话数回落至正常区间；4. 收紧 Any-Any 宽松策略，配置源地址黑名单与连接数限制，开启 SSL VPN 多因素认证。复盘要求：会话表使用率达到 80% 立即预警，外联测试服务器必须经过审批并限制扫描工具。'), 2, 0, 2),
('华为USG6555E防火墙会话表耗尽复盘', 5, 'MANUAL',
 '2026-10-09 15:40 监控告警显示互联网出口华为 HiSecEngine USG6555E 防火墙会话数达到上限，新建连接失败导致办公系统访问超时。排查发现内网一台测试服务器感染扫描程序，对外发起大量 SYN 扫描，会话表被占满。处置步骤：1. 执行 display firewall session table 统计 TOP 源 IP，定位异常主机 10.10.6.99；2. 将该主机所在接入端口临时隔离并断网查杀；3. 清理异常会话并缩短会话老化时间，确认会话数回落至正常区间；4. 收紧 Any-Any 宽松策略，配置源地址黑名单与连接数限制，开启 SSL VPN 多因素认证。复盘要求：会话表使用率达到 80% 立即预警，外联测试服务器必须经过审批并禁用扫描工具。',
 CHAR_LENGTH('2026-10-09 15:40 监控告警显示互联网出口华为 HiSecEngine USG6555E 防火墙会话数达到上限，新建连接失败导致办公系统访问超时。排查发现内网一台测试服务器感染扫描程序，对外发起大量 SYN 扫描，会话表被占满。处置步骤：1. 执行 display firewall session table 统计 TOP 源 IP，定位异常主机 10.10.6.99；2. 将该主机所在接入端口临时隔离并断网查杀；3. 清理异常会话并缩短会话老化时间，确认会话数回落至正常区间；4. 收紧 Any-Any 宽松策略，配置源地址黑名单与连接数限制，开启 SSL VPN 多因素认证。复盘要求：会话表使用率达到 80% 立即预警，外联测试服务器必须经过审批并禁用扫描工具。'), 2, 0, 3),
('核心业务服务器R740 RAID电池告警巡检记录', 1, 'MANUAL',
 '2026-08-12 例行巡检发现核心业务宿主机 Dell PowerEdge R740 iDRAC 告警日志出现 RAID 控制器电池电量衰减提示，磁盘阵列当前处于 Healthy 状态，业务系统运行正常。现场检查 iDRAC 硬件健康灯、磁盘 SMART 状态与 RAID 缓存策略，确认电池无法维持掉电保护。处置步骤：1. 在业务低峰期备份关键数据；2. 更换 RAID 控制器电池并等待充放电校准完成；3. 检查 iDRAC 带外管理口独立 VLAN 隔离与固件版本，升级至推荐版本；4. 恢复 RAID 写回缓存策略，持续观察 24 小时无告警。后续将该服务器 RAID 电池与硬盘坏道预警纳入月度巡检台账。',
 CHAR_LENGTH('2026-08-12 例行巡检发现核心业务宿主机 Dell PowerEdge R740 iDRAC 告警日志出现 RAID 控制器电池电量衰减提示，磁盘阵列当前处于 Healthy 状态，业务系统运行正常。现场检查 iDRAC 硬件健康灯、磁盘 SMART 状态与 RAID 缓存策略，确认电池无法维持掉电保护。处置步骤：1. 在业务低峰期备份关键数据；2. 更换 RAID 控制器电池并等待充放电校准完成；3. 检查 iDRAC 带外管理口独立 VLAN 隔离与固件版本，升级至推荐版本；4. 恢复 RAID 写回缓存策略，持续观察 24 小时无告警。后续将该服务器 RAID 电池与硬盘坏道预警纳入月度巡检台账。'), 2, 0, 3),
('Dell R740 RAID控制器电池衰减巡检记录', 1, 'MANUAL',
 '2026-09-03 例行巡检发现核心业务宿主机 Dell PowerEdge R740 iDRAC 告警日志出现 RAID 控制器电池电量衰减提示，磁盘阵列当前处于 Healthy 状态，业务系统运行正常。现场检查 iDRAC 硬件健康灯、磁盘 SMART 状态与 RAID 缓存策略，确认电池无法维持掉电保护。处置步骤：1. 在业务低峰期备份重要数据；2. 更换 RAID 控制器电池并等待充放电校准完成；3. 检查 iDRAC 带外管理口独立 VLAN 隔离与固件版本，升级至推荐版本；4. 恢复 RAID 写回缓存策略，持续观察 48 小时无告警。后续将该服务器 RAID 电池与硬盘坏道预警纳入每周巡检台账。',
 CHAR_LENGTH('2026-09-03 例行巡检发现核心业务宿主机 Dell PowerEdge R740 iDRAC 告警日志出现 RAID 控制器电池电量衰减提示，磁盘阵列当前处于 Healthy 状态，业务系统运行正常。现场检查 iDRAC 硬件健康灯、磁盘 SMART 状态与 RAID 缓存策略，确认电池无法维持掉电保护。处置步骤：1. 在业务低峰期备份重要数据；2. 更换 RAID 控制器电池并等待充放电校准完成；3. 检查 iDRAC 带外管理口独立 VLAN 隔离与固件版本，升级至推荐版本；4. 恢复 RAID 写回缓存策略，持续观察 48 小时无告警。后续将该服务器 RAID 电池与硬盘坏道预警纳入每周巡检台账。'), 2, 0, 2),
('出口路由器OSPF邻居震荡排查记录', 4, 'MANUAL',
 '2026-07-16 出口边界路由器 Cisco ISR4331 与汇聚交换机之间 OSPF 邻居频繁 Up/Down，日志出现 Dead timer expired。检查物理链路与光模块收发光功率，发现运营商专线链路存在间歇性丢包；接口 MTU 配置不一致也导致 DD 报文交互失败。处置：统一两端接口 MTU 与 OSPF MTU 检测配置，调整 hello 与 dead 计时器为 10 秒和 40 秒，更换故障光模块并申请运营商链路检测。恢复后观察 24 小时邻接关系稳定，路由表无抖动。',
 CHAR_LENGTH('2026-07-16 出口边界路由器 Cisco ISR4331 与汇聚交换机之间 OSPF 邻居频繁 Up/Down，日志出现 Dead timer expired。检查物理链路与光模块收发光功率，发现运营商专线链路存在间歇性丢包；接口 MTU 配置不一致也导致 DD 报文交互失败。处置：统一两端接口 MTU 与 OSPF MTU 检测配置，调整 hello 与 dead 计时器为 10 秒和 40 秒，更换故障光模块并申请运营商链路检测。恢复后观察 24 小时邻接关系稳定，路由表无抖动。'), 2, 0, 3),
('内网Web系统遭受DDoS攻击应急处置', 5, 'MANUAL',
 '2026-06-28 门户网站访问缓慢并伴随大量异常请求，防火墙威胁日志显示同一网段数百个源地址对 443 端口发起 HTTP Flood。安全团队立即启用清洗策略，对高频源 IP 限速并封禁恶意地址段，同时开启 SYN Cookie 与连接数限制。检查应用层日志发现攻击集中在登录接口，遂启用验证码与接口限流。处置完成后分析流量基线，补充 CDN 与 WAF 防护规则，建立攻击流量日报。',
 CHAR_LENGTH('2026-06-28 门户网站访问缓慢并伴随大量异常请求，防火墙威胁日志显示同一网段数百个源地址对 443 端口发起 HTTP Flood。安全团队立即启用清洗策略，对高频源 IP 限速并封禁恶意地址段，同时开启 SYN Cookie 与连接数限制。检查应用层日志发现攻击集中在登录接口，遂启用验证码与接口限流。处置完成后分析流量基线，补充 CDN 与 WAF 防护规则，建立攻击流量日报。'), 2, 0, 2),
('SSH弱口令暴力破解事件处置报告', 5, 'MANUAL',
 '安全监测平台发现核心交换机与服务器管理口在凌晨出现大量 SSH 登录失败记录，单一来源 IP 尝试常见弱口令超过两千次。核查确认设备仍在运行默认口令策略，部分运维账号使用简单密码。立即封禁攻击源地址，强制重置管理员与运维账号密码，启用 SSH 密钥认证并关闭 Telnet 服务，限制管理 VLAN 访问来源。后续完成全网弱口令扫描，将登录失败阈值告警接入监控平台。',
 CHAR_LENGTH('安全监测平台发现核心交换机与服务器管理口在凌晨出现大量 SSH 登录失败记录，单一来源 IP 尝试常见弱口令超过两千次。核查确认设备仍在运行默认口令策略，部分运维账号使用简单密码。立即封禁攻击源地址，强制重置管理员与运维账号密码，启用 SSH 密钥认证并关闭 Telnet 服务，限制管理 VLAN 访问来源。后续完成全网弱口令扫描，将登录失败阈值告警接入监控平台。'), 2, 0, 3),
('等保二级安全基线核查清单', 3, 'MANUAL',
 '按等保二级要求对网络设备、防火墙与服务器开展安全基线核查：账号口令复杂度与定期更换、登录失败锁定、远程管理协议仅允许 SSH 与 HTTPS、SNMP 团体字改为只读复杂字符串、NTP 时间同步、日志外发与留存不少于六个月、关闭不必要的服务与端口。核查中发现两台交换机 SNMPv2c 团体字为 public，已整改为 SNMPv3 并配置 ACL 白名单。',
 CHAR_LENGTH('按等保二级要求对网络设备、防火墙与服务器开展安全基线核查：账号口令复杂度与定期更换、登录失败锁定、远程管理协议仅允许 SSH 与 HTTPS、SNMP 团体字改为只读复杂字符串、NTP 时间同步、日志外发与留存不少于六个月、关闭不必要的服务与端口。核查中发现两台交换机 SNMPv2c 团体字为 public，已整改为 SNMPv3 并配置 ACL 白名单。'), 2, 0, 2),
('SSL VPN账号异常登录排查', 5, 'MANUAL',
 'SSL VPN 审计日志显示某离职员工账号在非工作时间从境外 IP 成功登录并访问内部财务系统。立即禁用该账号并踢出在线会话，重置关联账号密码与 VPN 证书。排查发现账号未随离职流程及时回收，且未启用多因素认证。整改措施：建立人事离职联动清单，VPN 强制启用短信或令牌 MFA，限制境外登录来源，高危操作留存审计日志。',
 CHAR_LENGTH('SSL VPN 审计日志显示某离职员工账号在非工作时间从境外 IP 成功登录并访问内部财务系统。立即禁用该账号并踢出在线会话，重置关联账号密码与 VPN 证书。排查发现账号未随离职流程及时回收，且未启用多因素认证。整改措施：建立人事离职联动清单，VPN 强制启用短信或令牌 MFA，限制境外登录来源，高危操作留存审计日志。'), 2, 0, 3),
('核心交换机固件版本升级巡检方案', 1, 'MANUAL',
 '计划对核心接入交换机华为 CloudEngine S5735-L24T4S 进行固件升级，当前版本 V200R022C00，目标版本修复了 STP 与 SNMP 相关缺陷。升级前完成配置文件备份、双机堆叠状态检查与业务流量低峰确认；升级窗口内逐台重启并验证堆叠、VLAN、链路聚合与生成树状态；升级后核对 display version、display cpu-usage 与日志告警。若 30 分钟内业务未恢复，立即回退至原版本。',
 CHAR_LENGTH('计划对核心接入交换机华为 CloudEngine S5735-L24T4S 进行固件升级，当前版本 V200R022C00，目标版本修复了 STP 与 SNMP 相关缺陷。升级前完成配置文件备份、双机堆叠状态检查与业务流量低峰确认；升级窗口内逐台重启并验证堆叠、VLAN、链路聚合与生成树状态；升级后核对 display version、display cpu-usage 与日志告警。若 30 分钟内业务未恢复，立即回退至原版本。'), 2, 0, 2),
('防火墙IPS特征库更新与策略复核记录', 1, 'MANUAL',
 '每月例行更新深信服下一代防火墙 AF-1000 的 IPS 特征库与 URL 分类库，当前 AF8.0.65 版本特征库已过期。更新前导出安全策略备份，更新后检查特征库版本号与引擎状态，复核 Any-Any 宽策略并关闭未使用端口，统计策略命中数优化冗余规则。同步验证威胁日志正常上报，确保新型 Web 攻击能够被及时拦截与告警。',
 CHAR_LENGTH('每月例行更新深信服下一代防火墙 AF-1000 的 IPS 特征库与 URL 分类库，当前 AF8.0.65 版本特征库已过期。更新前导出安全策略备份，更新后检查特征库版本号与引擎状态，复核 Any-Any 宽策略并关闭未使用端口，统计策略命中数优化冗余规则。同步验证威胁日志正常上报，确保新型 Web 攻击能够被及时拦截与告警。'), 2, 0, 3),
('机房UPS不间断电源切换演练记录', 1, 'MANUAL',
 '2026-05-20 在核心机房开展 UPS 市电中断切换演练，模拟市电输入断开后由 UPS 电池供电。演练前确认电池组健康状态与后备时间不少于 30 分钟，关停非关键测试设备。切换过程中核心交换机、防火墙与存储设备保持正常运行，记录电池电压与负载率；演练结束后恢复市电并检查充电状态，整理切换耗时与异常告警，修订机房断电应急预案。',
 CHAR_LENGTH('2026-05-20 在核心机房开展 UPS 市电中断切换演练，模拟市电输入断开后由 UPS 电池供电。演练前确认电池组健康状态与后备时间不少于 30 分钟，关停非关键测试设备。切换过程中核心交换机、防火墙与存储设备保持正常运行，记录电池电压与负载率；演练结束后恢复市电并检查充电状态，整理切换耗时与异常告警，修订机房断电应急预案。'), 2, 0, 2),
('安全设备日志留存与审计检查记录', 3, 'MANUAL',
 '依据网络安全法要求检查防火墙、交换机、服务器与堡垒机的日志留存情况。核对各设备 NTP 时间同步误差小于 1 秒，日志统一通过 Syslog 发送至日志审计平台，在线留存不少于六个月。检查中发现一台汇聚交换机日志级别设置为 warning，已调整为 informational 并补录平台白名单；确认管理员操作日志与登录日志均可正常检索导出。',
 CHAR_LENGTH('依据网络安全法要求检查防火墙、交换机、服务器与堡垒机的日志留存情况。核对各设备 NTP 时间同步误差小于 1 秒，日志统一通过 Syslog 发送至日志审计平台，在线留存不少于六个月。检查中发现一台汇聚交换机日志级别设置为 warning，已调整为 informational 并补录平台白名单；确认管理员操作日志与登录日志均可正常检索导出。'), 2, 0, 3);

SET FOREIGN_KEY_CHECKS = 1;
