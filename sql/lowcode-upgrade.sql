-- =============================================================
-- 低代码 Agent 平台升级（workflow / agent / tools / publish / sandbox）
--
-- 内容：
--   1. 新增 7 张表：版本快照 / 工具注册 / API 密钥 / 调用日志 / 收藏 / 人工介入问题
--   2. 既有表幂等 ALTER（information_schema 检查，可重复执行）
--   3. 基线快照迁移：已发布工作流与智能体自动生成 v1 快照
--   4. 菜单与按钮权限
--
-- 本脚本幂等，可重复执行。
-- ⚠ 注意：与 sql/jira-module.sql 相同，若重跑 sql/init-permissions.sql
--   （它会删除 menu_id >= 1000 的全部按钮与授权），需要再执行一次本脚本恢复。
-- =============================================================

USE ai_platform;

-- =============================================================
--  一、新增表
-- =============================================================

-- ---------------------- 工作流版本快照 ----------------------
CREATE TABLE IF NOT EXISTS wf_definition_version (
  version_id     BIGINT        NOT NULL AUTO_INCREMENT COMMENT '版本ID',
  def_id         BIGINT        NOT NULL COMMENT '定义ID',
  version        INT           NOT NULL COMMENT '版本号（发布时递增）',
  graph_json     MEDIUMTEXT    COMMENT '画布快照 JSON',
  input_schema   TEXT          COMMENT '入参定义快照 JSON 数组',
  skill_ids_json VARCHAR(512)  DEFAULT '[]' COMMENT '挂载技能ID快照 JSON 数组',
  change_log     VARCHAR(500)  DEFAULT NULL COMMENT '变更说明',
  publish_by     VARCHAR(64)   DEFAULT NULL COMMENT '发布人',
  publish_time   DATETIME      DEFAULT CURRENT_TIMESTAMP COMMENT '发布时间',
  create_time    DATETIME      DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (version_id),
  UNIQUE KEY uk_def_version (def_id, version)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='工作流版本快照表';

-- ---------------------- 智能体版本快照 ----------------------
CREATE TABLE IF NOT EXISTS agent_definition_version (
  version_id     BIGINT        NOT NULL AUTO_INCREMENT COMMENT '版本ID',
  agent_id       BIGINT        NOT NULL COMMENT '智能体ID',
  version        INT           NOT NULL COMMENT '版本号（发布时递增）',
  config_json    MEDIUMTEXT    COMMENT '智能体完整配置快照 JSON',
  change_log     VARCHAR(500)  DEFAULT NULL COMMENT '变更说明',
  publish_by     VARCHAR(64)   DEFAULT NULL COMMENT '发布人',
  publish_time   DATETIME      DEFAULT CURRENT_TIMESTAMP COMMENT '发布时间',
  create_time    DATETIME      DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (version_id),
  UNIQUE KEY uk_agent_version (agent_id, version)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='智能体版本快照表';

-- ---------------------- 工具/插件注册表 ----------------------
CREATE TABLE IF NOT EXISTS tool_definition (
  tool_id      BIGINT        NOT NULL AUTO_INCREMENT COMMENT '工具ID',
  tool_code    VARCHAR(64)   NOT NULL COMMENT '工具编码（全局唯一）',
  tool_name    VARCHAR(128)  NOT NULL COMMENT '工具名称',
  tool_type    VARCHAR(32)   NOT NULL COMMENT 'BUILTIN/WORKFLOW/SKILL_SCRIPT/CUSTOM_HTTP',
  description  VARCHAR(500)  DEFAULT NULL COMMENT '用途说明（给大模型看，决定何时调用）',
  icon         VARCHAR(128)  DEFAULT NULL COMMENT '图标 emoji',
  input_schema TEXT          COMMENT '入参 JSON Schema',
  output_desc  VARCHAR(500)  DEFAULT NULL COMMENT '出参说明',
  ref_id       BIGINT        DEFAULT NULL COMMENT '来源对象ID（WORKFLOW=def_id / SKILL_SCRIPT=script_id）',
  config_json  MEDIUMTEXT    COMMENT 'CUSTOM_HTTP 插件配置 JSON',
  dept_id      BIGINT        DEFAULT NULL COMMENT '归属部门（数据权限）',
  status       TINYINT       NOT NULL DEFAULT 0 COMMENT '0正常 1停用',
  del_flag     TINYINT       NOT NULL DEFAULT 0 COMMENT '删除标记 0存在 2删除',
  create_by    VARCHAR(64)   DEFAULT NULL,
  create_time  DATETIME      DEFAULT CURRENT_TIMESTAMP,
  update_by    VARCHAR(64)   DEFAULT NULL,
  update_time  DATETIME      DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  remark       VARCHAR(500)  DEFAULT NULL,
  PRIMARY KEY (tool_id),
  UNIQUE KEY uk_tool_code (tool_code),
  KEY idx_tool_dept (dept_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='工具/插件注册表';

-- ---------------------- API 密钥 ----------------------
CREATE TABLE IF NOT EXISTS api_key (
  key_id         BIGINT        NOT NULL AUTO_INCREMENT COMMENT '密钥ID',
  key_hash       VARCHAR(64)   NOT NULL COMMENT '密钥 SHA-256 哈希（密钥本体不落库）',
  key_prefix     VARCHAR(12)   DEFAULT NULL COMMENT '掩码前缀（如 pat_a1b2）',
  biz_type       VARCHAR(16)   NOT NULL COMMENT 'WORKFLOW / AGENT',
  biz_id         BIGINT        NOT NULL COMMENT '目标对象ID',
  name           VARCHAR(128)  DEFAULT NULL COMMENT '密钥名称',
  expire_time    DATETIME      DEFAULT NULL COMMENT '过期时间（空=永久有效）',
  rate_limit_pm  INT           DEFAULT 0 COMMENT '每分钟调用上限 0不限',
  status         TINYINT       NOT NULL DEFAULT 0 COMMENT '0有效 1已吊销',
  last_used_time DATETIME      DEFAULT NULL COMMENT '最近使用时间',
  create_by      VARCHAR(64)   DEFAULT NULL,
  create_time    DATETIME      DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (key_id),
  UNIQUE KEY uk_key_hash (key_hash),
  KEY idx_key_biz (biz_type, biz_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='开放接口 API 密钥';

-- ---------------------- 开放接口调用日志 ----------------------
CREATE TABLE IF NOT EXISTS api_call_log (
  log_id          BIGINT        NOT NULL AUTO_INCREMENT COMMENT '日志ID',
  key_id          BIGINT        DEFAULT NULL COMMENT '密钥ID',
  biz_type        VARCHAR(16)   DEFAULT NULL COMMENT 'WORKFLOW / AGENT',
  biz_id          BIGINT        DEFAULT NULL COMMENT '目标对象ID',
  request_summary TEXT          COMMENT '入参摘要（截断）',
  status_code     INT           DEFAULT NULL COMMENT '响应状态码',
  cost_ms         INT           DEFAULT NULL COMMENT '耗时毫秒',
  error_msg       VARCHAR(1000) DEFAULT NULL,
  create_time     DATETIME      DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (log_id),
  KEY idx_log_key (key_id, create_time),
  KEY idx_log_time (create_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='开放接口调用日志';

-- ---------------------- 应用收藏 ----------------------
CREATE TABLE IF NOT EXISTS app_favorite (
  fav_id      BIGINT       NOT NULL AUTO_INCREMENT COMMENT '收藏ID',
  biz_type    VARCHAR(16)  NOT NULL COMMENT 'WORKFLOW / AGENT',
  biz_id      BIGINT       NOT NULL COMMENT '应用对象ID',
  user_id     BIGINT       NOT NULL COMMENT '用户ID',
  create_time DATETIME     DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (fav_id),
  UNIQUE KEY uk_fav (biz_type, biz_id, user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='应用广场收藏表';

-- ---------------------- 工作流人工介入问题 ----------------------
CREATE TABLE IF NOT EXISTS wf_question (
  question_id BIGINT       NOT NULL AUTO_INCREMENT COMMENT '问题ID',
  instance_id BIGINT       NOT NULL COMMENT '实例ID',
  node_id     VARCHAR(64)  NOT NULL COMMENT '人工介入节点ID',
  question    TEXT         COMMENT '问题内容（渲染后）',
  answer      TEXT         COMMENT '人工回复内容',
  status      VARCHAR(16)  NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/ANSWERED/CANCELLED',
  create_time DATETIME     DEFAULT CURRENT_TIMESTAMP,
  answer_time DATETIME     DEFAULT NULL,
  answer_by   VARCHAR(64)  DEFAULT NULL COMMENT '回复人',
  PRIMARY KEY (question_id),
  KEY idx_q_instance (instance_id),
  KEY idx_q_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='工作流人工介入问题表';

-- =============================================================
--  二、既有表幂等 ALTER
-- =============================================================

-- -------------------- wf_definition --------------------
SET @exist := (SELECT COUNT(1) FROM information_schema.COLUMNS
               WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'wf_definition' AND COLUMN_NAME = 'published_version');
SET @sql := IF(@exist = 0,
    'ALTER TABLE wf_definition ADD COLUMN published_version INT DEFAULT NULL COMMENT ''当前线上版本号'' AFTER published',
    'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @exist := (SELECT COUNT(1) FROM information_schema.COLUMNS
               WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'wf_definition' AND COLUMN_NAME = 'store_listed');
SET @sql := IF(@exist = 0,
    'ALTER TABLE wf_definition ADD COLUMN store_listed TINYINT DEFAULT 1 COMMENT ''是否上架应用广场 1是 0否'' AFTER published_version',
    'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @exist := (SELECT COUNT(1) FROM information_schema.COLUMNS
               WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'wf_definition' AND COLUMN_NAME = 'audit_status');
SET @sql := IF(@exist = 0,
    'ALTER TABLE wf_definition ADD COLUMN audit_status VARCHAR(16) DEFAULT NULL COMMENT ''审核状态 PENDING/APPROVED/REJECTED'' AFTER store_listed',
    'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @exist := (SELECT COUNT(1) FROM information_schema.COLUMNS
               WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'wf_definition' AND COLUMN_NAME = 'use_count');
SET @sql := IF(@exist = 0,
    'ALTER TABLE wf_definition ADD COLUMN use_count INT DEFAULT 0 COMMENT ''广场使用次数'' AFTER audit_status',
    'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @exist := (SELECT COUNT(1) FROM information_schema.COLUMNS
               WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'wf_definition' AND COLUMN_NAME = 'last_used_time');
SET @sql := IF(@exist = 0,
    'ALTER TABLE wf_definition ADD COLUMN last_used_time DATETIME DEFAULT NULL COMMENT ''最近使用时间'' AFTER use_count',
    'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @exist := (SELECT COUNT(1) FROM information_schema.COLUMNS
               WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'wf_definition' AND COLUMN_NAME = 'audit_reject_reason');
SET @sql := IF(@exist = 0,
    'ALTER TABLE wf_definition ADD COLUMN audit_reject_reason VARCHAR(500) DEFAULT NULL COMMENT ''审核驳回原因'' AFTER last_used_time',
    'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- -------------------- wf_instance --------------------
SET @exist := (SELECT COUNT(1) FROM information_schema.COLUMNS
               WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'wf_instance' AND COLUMN_NAME = 'def_version');
SET @sql := IF(@exist = 0,
    'ALTER TABLE wf_instance ADD COLUMN def_version INT DEFAULT NULL COMMENT ''运行使用的版本号（草稿运行为空）'' AFTER def_code',
    'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @exist := (SELECT COUNT(1) FROM information_schema.COLUMNS
               WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'wf_instance' AND COLUMN_NAME = 'cancel_flag');
SET @sql := IF(@exist = 0,
    'ALTER TABLE wf_instance ADD COLUMN cancel_flag TINYINT DEFAULT 0 COMMENT ''取消标志 1已请求取消'' AFTER error_msg',
    'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @exist := (SELECT COUNT(1) FROM information_schema.COLUMNS
               WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'wf_instance' AND COLUMN_NAME = 'parent_run_id');
SET @sql := IF(@exist = 0,
    'ALTER TABLE wf_instance ADD COLUMN parent_run_id BIGINT DEFAULT NULL COMMENT ''父实例ID（子流程调用时）'' AFTER biz_no',
    'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- -------------------- wf_node_run --------------------
SET @exist := (SELECT COUNT(1) FROM information_schema.COLUMNS
               WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'wf_node_run' AND COLUMN_NAME = 'iteration');
SET @sql := IF(@exist = 0,
    'ALTER TABLE wf_node_run ADD COLUMN iteration INT DEFAULT NULL COMMENT ''循环迭代序号（循环节点体内执行时）'' AFTER seq_no',
    'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @exist := (SELECT COUNT(1) FROM information_schema.COLUMNS
               WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'wf_node_run' AND COLUMN_NAME = 'retry_count');
SET @sql := IF(@exist = 0,
    'ALTER TABLE wf_node_run ADD COLUMN retry_count INT DEFAULT 0 COMMENT ''重试次数'' AFTER tokens',
    'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @exist := (SELECT COUNT(1) FROM information_schema.COLUMNS
               WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'wf_node_run' AND COLUMN_NAME = 'error_policy');
SET @sql := IF(@exist = 0,
    'ALTER TABLE wf_node_run ADD COLUMN error_policy VARCHAR(16) DEFAULT NULL COMMENT ''错误处理策略 fail/skip/fallbackValue'' AFTER branch_taken',
    'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- -------------------- agent_definition --------------------
SET @exist := (SELECT COUNT(1) FROM information_schema.COLUMNS
               WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'agent_definition' AND COLUMN_NAME = 'mode');
SET @sql := IF(@exist = 0,
    'ALTER TABLE agent_definition ADD COLUMN mode VARCHAR(16) DEFAULT ''chat'' COMMENT ''编排模式 chat单轮/workflow工作流'' AFTER category',
    'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @exist := (SELECT COUNT(1) FROM information_schema.COLUMNS
               WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'agent_definition' AND COLUMN_NAME = 'workflow_id');
SET @sql := IF(@exist = 0,
    'ALTER TABLE agent_definition ADD COLUMN workflow_id BIGINT DEFAULT NULL COMMENT ''workflow 模式关联的工作流ID'' AFTER mode',
    'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @exist := (SELECT COUNT(1) FROM information_schema.COLUMNS
               WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'agent_definition' AND COLUMN_NAME = 'published_version');
SET @sql := IF(@exist = 0,
    'ALTER TABLE agent_definition ADD COLUMN published_version INT DEFAULT NULL COMMENT ''当前线上版本号'' AFTER status',
    'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @exist := (SELECT COUNT(1) FROM information_schema.COLUMNS
               WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'agent_definition' AND COLUMN_NAME = 'store_listed');
SET @sql := IF(@exist = 0,
    'ALTER TABLE agent_definition ADD COLUMN store_listed TINYINT DEFAULT 1 COMMENT ''是否上架应用广场 1是 0否'' AFTER published_version',
    'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @exist := (SELECT COUNT(1) FROM information_schema.COLUMNS
               WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'agent_definition' AND COLUMN_NAME = 'audit_status');
SET @sql := IF(@exist = 0,
    'ALTER TABLE agent_definition ADD COLUMN audit_status VARCHAR(16) DEFAULT NULL COMMENT ''审核状态 PENDING/APPROVED/REJECTED'' AFTER store_listed',
    'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @exist := (SELECT COUNT(1) FROM information_schema.COLUMNS
               WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'agent_definition' AND COLUMN_NAME = 'use_count');
SET @sql := IF(@exist = 0,
    'ALTER TABLE agent_definition ADD COLUMN use_count INT DEFAULT 0 COMMENT ''广场使用次数'' AFTER audit_status',
    'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @exist := (SELECT COUNT(1) FROM information_schema.COLUMNS
               WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'agent_definition' AND COLUMN_NAME = 'last_used_time');
SET @sql := IF(@exist = 0,
    'ALTER TABLE agent_definition ADD COLUMN last_used_time DATETIME DEFAULT NULL COMMENT ''最近使用时间'' AFTER use_count',
    'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @exist := (SELECT COUNT(1) FROM information_schema.COLUMNS
               WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'agent_definition' AND COLUMN_NAME = 'audit_reject_reason');
SET @sql := IF(@exist = 0,
    'ALTER TABLE agent_definition ADD COLUMN audit_reject_reason VARCHAR(500) DEFAULT NULL COMMENT ''审核驳回原因'' AFTER last_used_time',
    'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- -------------------- agent_conversation --------------------
SET @exist := (SELECT COUNT(1) FROM information_schema.COLUMNS
               WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'agent_conversation' AND COLUMN_NAME = 'variables_json');
SET @sql := IF(@exist = 0,
    'ALTER TABLE agent_conversation ADD COLUMN variables_json TEXT COMMENT ''会话变量 JSON'' AFTER summary',
    'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @exist := (SELECT COUNT(1) FROM information_schema.COLUMNS
               WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'agent_conversation' AND COLUMN_NAME = 'mode');
SET @sql := IF(@exist = 0,
    'ALTER TABLE agent_conversation ADD COLUMN mode VARCHAR(16) DEFAULT ''chat'' COMMENT ''会话模式 chat/workflow'' AFTER variables_json',
    'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- -------------------- agent_message --------------------
SET @exist := (SELECT COUNT(1) FROM information_schema.COLUMNS
               WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'agent_message' AND COLUMN_NAME = 'tool_calls_json');
SET @sql := IF(@exist = 0,
    'ALTER TABLE agent_message ADD COLUMN tool_calls_json MEDIUMTEXT COMMENT ''本轮工具调用记录 JSON'' AFTER content',
    'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @exist := (SELECT COUNT(1) FROM information_schema.COLUMNS
               WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'agent_message' AND COLUMN_NAME = 'tool_results_json');
SET @sql := IF(@exist = 0,
    'ALTER TABLE agent_message ADD COLUMN tool_results_json MEDIUMTEXT COMMENT ''本轮工具执行结果 JSON'' AFTER tool_calls_json',
    'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- -------------------- llm_model --------------------
SET @exist := (SELECT COUNT(1) FROM information_schema.COLUMNS
               WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'llm_model' AND COLUMN_NAME = 'support_tool');
SET @sql := IF(@exist = 0,
    'ALTER TABLE llm_model ADD COLUMN support_tool TINYINT DEFAULT 0 COMMENT ''是否支持工具调用(function calling) 1是 0否'' AFTER support_json',
    'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @exist := (SELECT COUNT(1) FROM information_schema.COLUMNS
               WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'llm_model' AND COLUMN_NAME = 'support_vision');
SET @sql := IF(@exist = 0,
    'ALTER TABLE llm_model ADD COLUMN support_vision TINYINT DEFAULT 0 COMMENT ''是否支持图片输入 1是 0否'' AFTER support_tool',
    'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- =============================================================
--  三、基线快照迁移（幂等：仅对没有快照的已发布对象生成 v1）
-- =============================================================

-- 已发布工作流 → v1 快照（技能绑定来自 skill_binding）
INSERT INTO wf_definition_version
  (def_id, version, graph_json, input_schema, skill_ids_json, change_log, publish_by, publish_time)
SELECT d.def_id, 1, d.graph_json, d.input_schema,
  COALESCE((SELECT CONCAT('[', GROUP_CONCAT(b.skill_id), ']')
            FROM skill_binding b
            WHERE b.biz_type = 'WORKFLOW' AND b.biz_id = d.def_id), '[]'),
  '升级自动生成基线快照', d.update_by, NOW()
FROM wf_definition d
WHERE d.published = 1
  AND NOT EXISTS (SELECT 1 FROM wf_definition_version v
                  WHERE v.def_id = d.def_id AND v.version = 1);

UPDATE wf_definition d
JOIN wf_definition_version v ON v.def_id = d.def_id AND v.version = 1
SET d.published_version = 1
WHERE d.published = 1 AND d.published_version IS NULL;

-- 已发布智能体 → v1 快照（config_json 为完整配置）
INSERT INTO agent_definition_version
  (agent_id, version, config_json, change_log, publish_by, publish_time)
SELECT a.agent_id, 1,
  JSON_OBJECT(
    'modelId', a.model_id,
    'systemPrompt', a.system_prompt,
    'prologue', a.prologue,
    'temperature', a.temperature,
    'maxTokens', a.max_tokens,
    'toolsJson', COALESCE(a.tools_json, '[]'),
    'knowledgeIds', COALESCE(a.knowledge_ids, ''),
    'variables', COALESCE(a.variables, '[]'),
    'mode', COALESCE(a.mode, 'chat'),
    'workflowId', a.workflow_id,
    'skillIds', COALESCE((SELECT CONCAT('[', GROUP_CONCAT(b.skill_id), ']')
                          FROM skill_binding b
                          WHERE b.biz_type = 'AGENT' AND b.biz_id = a.agent_id), '[]')
  ),
  '升级自动生成基线快照', a.update_by, NOW()
FROM agent_definition a
WHERE a.status = 1
  AND NOT EXISTS (SELECT 1 FROM agent_definition_version v
                  WHERE v.agent_id = a.agent_id AND v.version = 1);

UPDATE agent_definition a
JOIN agent_definition_version v ON v.agent_id = a.agent_id AND v.version = 1
SET a.published_version = 1
WHERE a.status = 1 AND a.published_version IS NULL;

-- =============================================================
--  四、菜单与按钮权限
-- =============================================================

-- 先清理本脚本管理的菜单（幂等），避免重复插入
DELETE FROM sys_role_menu WHERE menu_id IN
  (800, 8000, 8010, 8011, 8012, 8013, 8014,
   810, 8100, 8110, 8111, 8112, 830, 8310,
   820, 8200,
   3006, 3014, 4006);
DELETE FROM sys_menu WHERE menu_id IN
  (800, 8000, 8010, 8011, 8012, 8013, 8014,
   810, 8100, 8110, 8111, 8112, 830, 8310,
   820, 8200,
   3006, 3014, 4006);

-- 顶部目录：工具中心
INSERT INTO sys_menu
  (menu_id, menu_name, parent_id, order_num, path, component, menu_type, visible, status, perms, icon, remark, create_by)
VALUES
  (800, '工具中心', 0, 8, '/tools', NULL, 'M', 0, 0, '', 'Box', '工具/插件注册中心', 'admin'),
  (8000, '插件管理', 800, 1, 'list', 'tools/list/index', 'C', 0, 0, 'tools:def:list', 'Grid', '工具与插件管理', 'admin');

-- 工具按钮
INSERT INTO sys_menu
  (menu_id, menu_name, parent_id, order_num, path, component, menu_type, visible, status, perms, icon, remark, create_by)
VALUES
  (8010, '工具查询', 8000, 1, '', NULL, 'F', 0, 0, 'tools:def:list',   '#', '工具查询', 'admin'),
  (8011, '工具新增', 8000, 2, '', NULL, 'F', 0, 0, 'tools:def:add',    '#', '工具新增', 'admin'),
  (8012, '工具修改', 8000, 3, '', NULL, 'F', 0, 0, 'tools:def:edit',   '#', '工具修改', 'admin'),
  (8013, '工具删除', 8000, 4, '', NULL, 'F', 0, 0, 'tools:def:remove', '#', '工具删除', 'admin'),
  (8014, '工具测试', 8000, 5, '', NULL, 'F', 0, 0, 'tools:def:test',   '#', '工具试运行', 'admin');

-- 顶部目录：发布渠道
INSERT INTO sys_menu
  (menu_id, menu_name, parent_id, order_num, path, component, menu_type, visible, status, perms, icon, remark, create_by)
VALUES
  (810, '发布渠道', 0, 9, '/publish', NULL, 'M', 0, 0, '', 'Promotion', 'API 发布与审核', 'admin'),
  (8100, 'API 密钥', 810, 1, 'apikey', 'publish/apikey/index', 'C', 0, 0, 'publish:apikey:list', 'Key', '开放接口密钥管理', 'admin'),
  (830,  '发布审核', 810, 2, 'audit',  'publish/audit/index',  'C', 0, 0, 'publish:audit:list', 'Stamp', '发布审核（开关开启时生效）', 'admin');

INSERT INTO sys_menu
  (menu_id, menu_name, parent_id, order_num, path, component, menu_type, visible, status, perms, icon, remark, create_by)
VALUES
  (8110, '密钥查询', 8100, 1, '', NULL, 'F', 0, 0, 'publish:apikey:list',   '#', '密钥查询', 'admin'),
  (8111, '密钥生成', 8100, 2, '', NULL, 'F', 0, 0, 'publish:apikey:add',    '#', '密钥生成', 'admin'),
  (8112, '密钥吊销', 8100, 3, '', NULL, 'F', 0, 0, 'publish:apikey:remove', '#', '密钥吊销', 'admin'),
  (8310, '审核操作', 830,  1, '', NULL, 'F', 0, 0, 'publish:audit:review',  '#', '发布审核通过/驳回', 'admin');

-- 顶部目录：应用广场（登录即可用）
INSERT INTO sys_menu
  (menu_id, menu_name, parent_id, order_num, path, component, menu_type, visible, status, perms, icon, remark, create_by)
VALUES
  (820,  '应用广场', 0, 10, '/store', NULL, 'M', 0, 0, '', 'ShoppingBag', '已发布应用广场', 'admin'),
  (8200, '应用市场', 820, 1, 'apps', 'store/index', 'C', 0, 0, 'store:app:list', 'Shop', '浏览与使用已发布应用', 'admin');

-- 工作流 / 智能体新增按钮（挂在既有菜单 300/301/400 下）
INSERT INTO sys_menu
  (menu_id, menu_name, parent_id, order_num, path, component, menu_type, visible, status, perms, icon, remark, create_by)
VALUES
  (3006, '版本历史', 300, 7, '', NULL, 'F', 0, 0, 'workflow:def:version',  '#', '工作流版本历史与回滚', 'admin'),
  (3014, '人工回复', 301, 5, '', NULL, 'F', 0, 0, 'workflow:question:answer', '#', '人工介入节点回复', 'admin'),
  (4006, '智能体版本', 400, 7, '', NULL, 'F', 0, 0, 'agent:def:version', '#', '智能体版本历史', 'admin');

-- 授权：超级管理员(1) 与部门主管(2)；应用广场额外授予普通员工(3)
INSERT INTO sys_role_menu (role_id, menu_id)
SELECT r.role_id, m.menu_id
FROM sys_role r
JOIN sys_menu m ON m.menu_id IN
  (800, 8000, 8010, 8011, 8012, 8013, 8014,
   810, 8100, 8110, 8111, 8112, 830, 8310,
   820, 8200,
   3006, 3014, 4006)
WHERE r.role_id IN (1, 2)
  AND NOT EXISTS (SELECT 1 FROM sys_role_menu rm
                  WHERE rm.role_id = r.role_id AND rm.menu_id = m.menu_id);

INSERT INTO sys_role_menu (role_id, menu_id)
SELECT r.role_id, m.menu_id
FROM sys_role r
JOIN sys_menu m ON m.menu_id IN (820, 8200)
WHERE r.role_id IN (3)
  AND NOT EXISTS (SELECT 1 FROM sys_role_menu rm
                  WHERE rm.role_id = r.role_id AND rm.menu_id = m.menu_id);

-- ------------------ 校验 ------------------
SELECT '新增表' AS item, COUNT(1) AS cnt FROM information_schema.TABLES
WHERE TABLE_SCHEMA = DATABASE()
  AND TABLE_NAME IN ('wf_definition_version','agent_definition_version','tool_definition',
                     'api_key','api_call_log','app_favorite','wf_question')
UNION ALL
SELECT '基线工作流快照', COUNT(1) FROM wf_definition_version WHERE version = 1
UNION ALL
SELECT '基线智能体快照', COUNT(1) FROM agent_definition_version WHERE version = 1
UNION ALL
SELECT '本脚本菜单', COUNT(1) FROM sys_menu
WHERE menu_id IN (800, 8000, 8010, 8011, 8012, 8013, 8014, 810, 8100, 8110, 8111, 8112,
                  820, 8200, 830, 8310, 3006, 3014, 4006);
