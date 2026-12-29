-- =============================================================================
-- 安全知识库高质量预置语料（同学 B 负责 · 15 条精选网络安全与运维 SOP/漏洞/基线切片）
-- 特点：
--   1. 幂等执行（按 chunk_title 判重，重复导入不产生重复切片）
--   2. 严格覆盖 ops_asset 全部 6 款细粒度设备型号 + 通用等保 2.0 / PDCERF 应急规范
--   3. 支持 MySQL 8 ngram 全文检索 + 一键调用 /api/kb/reindex 批量补全语义向量
-- =============================================================================

USE `ops_guard_db`;
SET NAMES utf8mb4;

INSERT INTO `kb_knowledge_chunk`
(`source_doc_id`, `source_title`, `knowledge_type`, `device_model_tag`, `chunk_index`, `chunk_title`, `chunk_content`, `enabled`, `creator_id`)
SELECT NULL, '华为 S5735 交换机接入层 STP 环路与广播风暴应急 SOP', 'SOP', 'HW-S5735-L24T4S', 0,
       '华为 S5735 交换机接入层 STP 环路与广播风暴应急 SOP · 片段#1',
       '当华为 CloudEngine S5735-L24T4S 接入交换机出现 CPU 利用率持续超过 85%、业务丢包或管理口卡顿时，首先怀疑二层接入环路引发广播风暴。处置步骤：1. 执行 display cpu-usage 与 display cpu-defend statistics 确认 ARP/Broadcast 上送 CPU 丢包激增；2. 执行 display stp brief 与 display mac-address flapping record 定位发生 MAC 漂移或端口角色异常的接入接口；3. 对异常边缘端口立即执行 shutdown 止损，并在接入端口补齐 stp edged-port enable、stp bpdu-protection 与 storm-control broadcast min-rate 1000 max-rate 2000 限速保护；4. 现场排查私接傻瓜交换机或双网线回环后方可恢复端口。',
       1, 2
WHERE NOT EXISTS (SELECT 1 FROM `kb_knowledge_chunk` WHERE `chunk_title` = '华为 S5735 交换机接入层 STP 环路与广播风暴应急 SOP · 片段#1');

INSERT INTO `kb_knowledge_chunk`
(`source_doc_id`, `source_title`, `knowledge_type`, `device_model_tag`, `chunk_index`, `chunk_title`, `chunk_content`, `enabled`, `creator_id`)
SELECT NULL, '华为交换机 SSHv2 安全加固与防暴力破解基线', 'SECURITY_POLICY', 'HW-S5735-L24T4S', 0,
       '华为交换机 SSHv2 安全加固与防暴力破解基线 · 片段#1',
       '针对华为 S5735 系列交换机的远程运维安全加固要求：1. 严禁开启明文 Telnet 服务，执行 undo telnet server enable 并仅在 user-interface vty 0 4 下配置 protocol inbound ssh；2. 强制启用 SSHv2（undo ssh server compatible-ssh1x enable），绑定源 IP 管理白名单 ACL（acl 2000 仅放通运维堡垒机网段）；3. 开启登录失败锁定策略（aaa 下配置 local-aaa-user password policy administrator，连续失败 5 次锁定 15 分钟），口令长度不少于 10 位且包含大小写字母、数字与特殊字符；4. 开启 info-center 日志外发至统一 SIEM 服务器，审计日志本地留存不少于 180 天。',
       1, 2
WHERE NOT EXISTS (SELECT 1 FROM `kb_knowledge_chunk` WHERE `chunk_title` = '华为交换机 SSHv2 安全加固与防暴力破解基线 · 片段#1');

INSERT INTO `kb_knowledge_chunk`
(`source_doc_id`, `source_title`, `knowledge_type`, `device_model_tag`, `chunk_index`, `chunk_title`, `chunk_content`, `enabled`, `creator_id`)
SELECT NULL, '新华三 H3C S5560X 汇聚交换机光模块衰减与接口错包排查指南', 'SOP', 'H3C-S5560X-30C', 0,
       '新华三 H3C S5560X 汇聚交换机光模块衰减与接口错包排查指南 · 片段#1',
       'H3C S5560X-30C 汇聚交换机若出现上联链路震荡、CRC 错包持续增长或业务间歇抖动，优先排查光功率衰减与光纤端面污染。核查步骤：1. 执行 display transceiver diagnosis interface 查看光模块收发光功率（RX Power 低于 -14dBm 需预警，低于 -18dBm 判定严重衰减）及温度偏置电流；2. 执行 display interface 核查 Input errors、CRC、Frame 及 Giants 计数增量；3. 核对 display logbuffer 是否伴随 OPTICAL_ALARM 或 LINK_UPDOWN 告警；4. 变更窗口内使用光纤清洁笔清洁跳线端面，必要时更换同规格单模/多模光模块并切换至冗余聚合口（Bridge-Aggregation）保障业务无损。',
       1, 2
WHERE NOT EXISTS (SELECT 1 FROM `kb_knowledge_chunk` WHERE `chunk_title` = '新华三 H3C S5560X 汇聚交换机光模块衰减与接口错包排查指南 · 片段#1');

INSERT INTO `kb_knowledge_chunk`
(`source_doc_id`, `source_title`, `knowledge_type`, `device_model_tag`, `chunk_index`, `chunk_title`, `chunk_content`, `enabled`, `creator_id`)
SELECT NULL, 'H3C 交换机 SNMPv2c 弱团体字治理与 SNMPv3 升级规范', 'SECURITY_POLICY', 'H3C-S5560X-30C', 0,
       'H3C 交换机 SNMPv2c 弱团体字治理与 SNMPv3 升级规范 · 片段#1',
       '若巡检发现 H3C S5560X-30C 仍使用默认 SNMPv2c 团体字（如 public / private）或未限制管理源地址，存在设备配置信息泄露及未授权写改风险（高危）。整改方案：1. 执行 display current-configuration | include snmp 检查现网团体字与访问权限；2. 立即删除弱读写团体字（undo snmp-agent community write private），若短期兼容旧网管必须绑定只读 ACL 仅允许网管服务器 IP 访问；3. 推荐升级至 SNMPv3 authPriv 模式（SHA256 认证 + AES128 加密），关闭不必要的 SNMP Trap 明文外发；4. 复测验证非白名单网段 snmpwalk 超时拒绝。',
       1, 2
WHERE NOT EXISTS (SELECT 1 FROM `kb_knowledge_chunk` WHERE `chunk_title` = 'H3C 交换机 SNMPv2c 弱团体字治理与 SNMPv3 升级规范 · 片段#1');

INSERT INTO `kb_knowledge_chunk`
(`source_doc_id`, `source_title`, `knowledge_type`, `device_model_tag`, `chunk_index`, `chunk_title`, `chunk_content`, `enabled`, `creator_id`)
SELECT NULL, '思科 ISR 4331 IOS-XE Web UI 提权漏洞（CVE-2023-20198）应急加固', 'VULNERABILITY', 'CISCO-ISR4331', 0,
       '思科 ISR 4331 IOS-XE Web UI 提权漏洞（CVE-2023-20198）应急加固 · 片段#1',
       'Cisco ISR 4331 运行 IOS-XE 17.6 等版本若对外暴露 HTTP/HTTPS Web UI 管理界面，极易受到 CVE-2023-20198（CVSS 10.0 严重级）未授权创建特权账号并植入恶意后门攻击。应急处置：1. 立即执行 show running-config | include ip http 检查是否启用 ip http server 或 ip http secure-server；2. 核查 show running-config | include username 及 show logging 是否出现未知 level 15 账户（如 cisco_tac_admin）或异常配置变更；3. 立刻在全局配置下执行 no ip http server 与 no ip http secure-server 关闭 Web UI，仅保留带源 IP 白名单 ACL 的 SSHv2 带内/带外管理；4. 尽快安排变更窗口升级至官方修复版 IOS-XE 镜像并全面轮换设备特权口令。',
       1, 2
WHERE NOT EXISTS (SELECT 1 FROM `kb_knowledge_chunk` WHERE `chunk_title` = '思科 ISR 4331 IOS-XE Web UI 提权漏洞（CVE-2023-20198）应急加固 · 片段#1');

INSERT INTO `kb_knowledge_chunk`
(`source_doc_id`, `source_title`, `knowledge_type`, `device_model_tag`, `chunk_index`, `chunk_title`, `chunk_content`, `enabled`, `creator_id`)
SELECT NULL, '出口边界路由器 NAT 会话耗尽与路由震荡应急排查 SOP', 'SOP', 'CISCO-ISR4331', 0,
       '出口边界路由器 NAT 会话耗尽与路由震荡应急排查 SOP · 片段#1',
       '思科 ISR 4331 出口路由器出现外网访问超时、新连接无法建立或 BGP/OSPF 邻居反复重置时：1. 执行 show ip nat statistics 与 show ip nat translations total 检查 NAT 端口池利用率是否超过 85%，排查是否存在内网主机中招发包打满会话；2. 执行 show ip route summary、show ip ospf neighbor 与 show logging 核查链路 Flapping 与内存告警；3. 针对异常内网源 IP 临时在入接口应用 ACL 限流隔离，合理缩短 NAT UDP/ICMP 超时时间（ip nat translation udp-timeout 60）；4. 若为运营商上联链路抖动，验证双出口健康探测（IP SLA）是否正常触发主备切换。',
       1, 2
WHERE NOT EXISTS (SELECT 1 FROM `kb_knowledge_chunk` WHERE `chunk_title` = '出口边界路由器 NAT 会话耗尽与路由震荡应急排查 SOP · 片段#1');

INSERT INTO `kb_knowledge_chunk`
(`source_doc_id`, `source_title`, `knowledge_type`, `device_model_tag`, `chunk_index`, `chunk_title`, `chunk_content`, `enabled`, `creator_id`)
SELECT NULL, '华为 USG6555E 防火墙会话表打满与 DDoS/SYN Flood 应急处置', 'SOP', 'HW-USG6555E', 0,
       '华为 USG6555E 防火墙会话表打满与 DDoS/SYN Flood 应急处置 · 片段#1',
       '华为 HiSecEngine USG6555E 互联网出口防火墙在遭受 SYN Flood、UDP Flood 或扫描器探测时，常表现为新建会话飙升、会话表利用率突破 80%、CPU 居高不下。应急步骤：1. 执行 display firewall session table statistics 与 display firewall statistics system discard 确认半开连接数与丢包原因；2. 执行 display firewall session table top-source-ip 快速定位攻击源 IP 或异常被控内网主机；3. 开启抗 DDoS 攻击防范（firewall defend syn-flood enable、源地址验证与单源会话限流），并将恶意公网源 IP 加入动态黑名单（firewall blacklist item）；4. 联动上游 ISP 流量清洗中心，同步留存威胁日志包头用于溯源取证。',
       1, 2
WHERE NOT EXISTS (SELECT 1 FROM `kb_knowledge_chunk` WHERE `chunk_title` = '华为 USG6555E 防火墙会话表打满与 DDoS/SYN Flood 应急处置 · 片段#1');

INSERT INTO `kb_knowledge_chunk`
(`source_doc_id`, `source_title`, `knowledge_type`, `device_model_tag`, `chunk_index`, `chunk_title`, `chunk_content`, `enabled`, `creator_id`)
SELECT NULL, '出口防火墙 Any-Any 宽放通策略收敛与 SSL VPN MFA 加固规范', 'SECURITY_POLICY', 'HW-USG6555E', 0,
       '出口防火墙 Any-Any 宽放通策略收敛与 SSL VPN MFA 加固规范 · 片段#1',
       '防火墙安全策略必须遵循最小权限原则：1. 严禁在 untrust 到 dmz/trust 区域保留源地址 Any、目的地址 Any、服务 Any 的高危全放通规则，必须按具体业务五元组精确拆解并记录策略归属人与到期时间；2. 每季度利用 display security-policy hit-count 审计零命中及过宽策略并执行下线收敛；3. 针对 USG6555E 的 SSL VPN 远程接入，必须强制开启双因素认证（MFA/动态令牌），关闭弱加密套件（TLS 1.0/1.1），并限制单账号并发登录与空闲超时自动断连。',
       1, 2
WHERE NOT EXISTS (SELECT 1 FROM `kb_knowledge_chunk` WHERE `chunk_title` = '出口防火墙 Any-Any 宽放通策略收敛与 SSL VPN MFA 加固规范 · 片段#1');

INSERT INTO `kb_knowledge_chunk`
(`source_doc_id`, `source_title`, `knowledge_type`, `device_model_tag`, `chunk_index`, `chunk_title`, `chunk_content`, `enabled`, `creator_id`)
SELECT NULL, '深信服 AF-1000 防火墙 IPS 特征库过期与 Web 攻击漏报处置', 'VULNERABILITY', 'SF-AF-1000', 0,
       '深信服 AF-1000 防火墙 IPS 特征库过期与 Web 攻击漏报处置 · 片段#1',
       '深信服下一代防火墙 AF-1000 若 IPS 入侵防御规则库、僵木蠕特征库或 WAF 漏洞库超过 30 天未更新，将无法识别最新披露的远程代码执行（RCE）、SQL 注入及反序列化利用载荷，属于高危防护盲区。处置流程：1. 登录 AF 控制台核对【系统】-【系统更新】中 IPS/WAF/防病毒特征库版本日期与授权有效期；2. 离线隔离网段需通过官方安全中心下载离线升级包校验 SHA256 后导入更新；3. 核查内网核心业务区防护策略是否误设为“仅检测记录”而非“拦截”，对高危 CVE 规则（如 Log4j2、Fastjson、Shiro）强制开启拦截动作并触发告警通知；4. 导出近 7 天 IPS 拦截 TOP10 源 IP 排查内网横向扫描行为。',
       1, 2
WHERE NOT EXISTS (SELECT 1 FROM `kb_knowledge_chunk` WHERE `chunk_title` = '深信服 AF-1000 防火墙 IPS 特征库过期与 Web 攻击漏报处置 · 片段#1');

INSERT INTO `kb_knowledge_chunk`
(`source_doc_id`, `source_title`, `knowledge_type`, `device_model_tag`, `chunk_index`, `chunk_title`, `chunk_content`, `enabled`, `creator_id`)
SELECT NULL, '内网隔离防火墙策略冗余清理与高负载处置 SOP', 'SOP', 'SF-AF-1000', 0,
       '内网隔离防火墙策略冗余清理与高负载处置 SOP · 片段#1',
       '当内网隔离防火墙 AF-1000 出现 CPU 持续超过 80% 或内存占用异常升高时：1. 核查实时流量与会话排行，识别是否由全盘备份、大文件明文同步或异常端口扫描引起的内容检测引擎过载；2. 审计访问控制策略列表，合并重复/冲突条目并清理过期临时测试策略，将高频合法内网流量策略前置减少逐条匹配开销；3. 对数据库备份等高吞吐可信加密隧道按规范配置免深度拆包白名单（保留五元组控制），同时开启 HA 双机主备切换状态巡检，防止单点故障引发业务中断。',
       1, 2
WHERE NOT EXISTS (SELECT 1 FROM `kb_knowledge_chunk` WHERE `chunk_title` = '内网隔离防火墙策略冗余清理与高负载处置 SOP · 片段#1');

INSERT INTO `kb_knowledge_chunk`
(`source_doc_id`, `source_title`, `knowledge_type`, `device_model_tag`, `chunk_index`, `chunk_title`, `chunk_content`, `enabled`, `creator_id`)
SELECT NULL, 'Dell R740 宿主机 RAID 电池告警、磁盘坏道与 iDRAC 带外隔离 SOP', 'SOP', 'DELL-R740', 0,
       'Dell R740 宿主机 RAID 电池告警、磁盘坏道与 iDRAC 带外隔离 SOP · 片段#1',
       'Dell PowerEdge R740 核心宿主机日常巡检发现前面板琥珀色闪烁、RAID 卡电池（BBU/NVDIMM）衰减或磁盘 Predictive Failure 坏道预警时：1. 通过独立带外管理网段登录 iDRAC 核查 System Event Log（SEL）与 Storage 物理磁盘 SMART 状态，严禁直接热拔未标记 Offline 的成员盘；2. 立即确认虚拟化集群/数据库备份完整性，触发热迁移将核心虚机迁出风险宿主机；3. 备齐同型号企业级硬盘按单盘更换流程重建 RAID 阵列，若 RAID 电池失效导致写缓存自动降级为 Write-Through 引发 IO 变慢，须优先更换电池模块；4. 安全基线要求：iDRAC 独立管理口必须划分专用带外管理 VLAN，严禁接入业务网或公网，禁用默认 root/calvin 口令并关闭非必要 IPMI over LAN。',
       1, 2
WHERE NOT EXISTS (SELECT 1 FROM `kb_knowledge_chunk` WHERE `chunk_title` = 'Dell R740 宿主机 RAID 电池告警、磁盘坏道与 iDRAC 带外隔离 SOP · 片段#1');

INSERT INTO `kb_knowledge_chunk`
(`source_doc_id`, `source_title`, `knowledge_type`, `device_model_tag`, `chunk_index`, `chunk_title`, `chunk_content`, `enabled`, `creator_id`)
SELECT NULL, '关键业务宿主机 Linux SSH 暴力破解与异常挖矿进程应急处置案例', 'CASE', 'DELL-R740', 0,
       '关键业务宿主机 Linux SSH 暴力破解与异常挖矿进程应急处置案例 · 片段#1',
       '历史安全事件复盘（严重级）：某台 Dell R740 宿主机 CPU 利用率长期 100% 且外联未知境外矿池 IP。根因为测试阶段开放了 SSH 密码登录且存在弱口令账户。标准处置流程：1. 断网隔离（优先保留内存与磁盘现场，通过防火墙阻断异常外联 IP，避免直接重启导致挖矿样本丢失）；2. 使用 ss -antp、ps -ef --forest、crontab -l、/etc/rc.local 与 ~/.ssh/authorized_keys 全面排查隐藏进程、定时任务持久化与非法公钥；3. 审计 /var/log/secure 定位首次入侵源 IP 与失陷账户，全面锁定并重置系统口令；4. 启用 SSH 密钥认证（PasswordAuthentication no）、部署 fail2ban 并由运维主管验收复查后方可重新并网。',
       1, 2
WHERE NOT EXISTS (SELECT 1 FROM `kb_knowledge_chunk` WHERE `chunk_title` = '关键业务宿主机 Linux SSH 暴力破解与异常挖矿进程应急处置案例 · 片段#1');

INSERT INTO `kb_knowledge_chunk`
(`source_doc_id`, `source_title`, `knowledge_type`, `device_model_tag`, `chunk_index`, `chunk_title`, `chunk_content`, `enabled`, `creator_id`)
SELECT NULL, '网络安全等级保护 2.0（三级）网络与安全设备合规基线', 'SECURITY_POLICY', NULL, 0,
       '网络安全等级保护 2.0（三级）网络与安全设备合规基线 · 片段#1',
       '依据 GB/T 22239-2019 等保 2.0 三级要求，企业网络设备与安全设备必须满足以下强制基线：1. 身份鉴别：管理员账号实行一人一号实名制，禁止多人共用 admin，口令复杂度至少 8-12 位混合字符并每 90 天强制轮换，启用登录失败处理（5 次失败锁定 15 分钟）及 15 分钟无操作自动超时退出；2. 远程管理：强制使用 SSHv2/HTTPS/SNMPv3 等加密协议，彻底关闭 Telnet/HTTP 明文管理口，严格通过运维堡垒机双因素认证跳转访问；3. 安全审计：开启全量操作与告警日志并实时同步至集中日志审计平台（Syslog/SIEM），留存周期不少于 6 个月；4. 边界防护：严格划分核心业务区、DMZ 区与带外管理区，禁止跨安全域无管控直连。',
       1, 2
WHERE NOT EXISTS (SELECT 1 FROM `kb_knowledge_chunk` WHERE `chunk_title` = '网络安全等级保护 2.0（三级）网络与安全设备合规基线 · 片段#1');

INSERT INTO `kb_knowledge_chunk`
(`source_doc_id`, `source_title`, `knowledge_type`, `device_model_tag`, `chunk_index`, `chunk_title`, `chunk_content`, `enabled`, `creator_id`)
SELECT NULL, '企业网络安全事件 PDCERF 六阶段应急响应标准流程', 'SOP', NULL, 0,
       '企业网络安全事件 PDCERF 六阶段应急响应标准流程 · 片段#1',
       '面对网络中断、入侵告警或严重配置风险，运维团队严格遵循 PDCERF 六阶段应急处置规范：1. 准备（Preparation）：维护准确设备台账、离线固件备份、应急联系人与隔离策略预案；2. 检测（Detection）：结合巡检文档、设备告警日志与查重历史案例判定事件真实性与风险等级（LOW/MEDIUM/HIGH/CRITICAL）；3. 抑制（Containment）：第一时间阻断攻击源、关闭环路端口或隔离受影响网段防止横向扩散；4. 根除（Eradication）：修补 CVE 漏洞、清除后门持久化与收敛错误策略；5. 恢复（Recovery）：按业务优先级逐步恢复服务并持续观察关键指标 24 小时；6. 复盘跟踪（Follow-up）：形成标准化复盘报告提交主管审核，同步入安全知识库并关闭风险处置工单。',
       1, 2
WHERE NOT EXISTS (SELECT 1 FROM `kb_knowledge_chunk` WHERE `chunk_title` = '企业网络安全事件 PDCERF 六阶段应急响应标准流程 · 片段#1');

INSERT INTO `kb_knowledge_chunk`
(`source_doc_id`, `source_title`, `knowledge_type`, `device_model_tag`, `chunk_index`, `chunk_title`, `chunk_content`, `enabled`, `creator_id`)
SELECT NULL, '高频重复故障与高相似巡检文档的复发根因分析规范', 'CASE', NULL, 0,
       '高频重复故障与高相似巡检文档的复发根因分析规范 · 片段#1',
       '当 SimHash + LSH 文本查重引擎检测到当前提交的运维巡检/故障记录与历史文档相似度超过 80%（海明距离 <= 12）时，运维研判智能体需重点区分两类场景：场景 A（重复套用模板/敷衍填报）：需核实关键设备指标、时间戳与现场设备照片是否与本次巡检一致，避免掩盖真实隐患；场景 B（同类故障反复复发）：说明前期应急处置仅做到“重启/临时止损”而未彻底消除根因（例如未开启端口 BPDU 保护、未更换老化光模块或未修补固件 CVE 漏洞）。对于复发性故障，风险等级应至少上调一级（如由 MEDIUM 上调至 HIGH），并强制转为风险处置工单由运维主管跟踪根治验收。',
       1, 2
WHERE NOT EXISTS (SELECT 1 FROM `kb_knowledge_chunk` WHERE `chunk_title` = '高频重复故障与高相似巡检文档的复发根因分析规范 · 片段#1');
