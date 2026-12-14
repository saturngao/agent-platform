-- =============================================================
--  JIRA 项目管理模块（jira-module.sql）
--  建表（CREATE TABLE IF NOT EXISTS，可重复执行，不丢数据）
--  + 菜单/按钮权限（幂等：先清理 800~80199 段再插入）
--  + 角色授权（仅超级管理员 role_id=1）
--  执行前提：已执行 schema.sql / init-permissions.sql
--  表字符集与库默认一致（utf8mb4_general_ci），避免与 sys_user 跨表字符串
--  比较时出现 collation 冲突；早期建的库可用
--  ALTER TABLE <表名> CONVERT TO CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci 对齐。
--  ⚠ 注意：init-permissions.sql 重跑会删除 menu_id >= 1000 的按钮
--    授权，其中不含本脚本（800~80199 段独立），但重跑任何权限
--    脚本后建议补跑本脚本以确保 JIRA 菜单/授权完整。
-- =============================================================

USE ai_platform;

SET FOREIGN_KEY_CHECKS = 0;

-- ------------------------------------------------------------
-- 1. DDL
-- ------------------------------------------------------------

CREATE TABLE IF NOT EXISTS `jira_project` (
  `project_id`   BIGINT NOT NULL AUTO_INCREMENT COMMENT '项目ID',
  `project_key`  VARCHAR(16)  NOT NULL COMMENT '项目键(全局唯一,字母数字2-10)',
  `name`         VARCHAR(100) NOT NULL COMMENT '项目名称',
  `type`         VARCHAR(20)  NOT NULL DEFAULT 'SOFTWARE' COMMENT '项目类型: SOFTWARE/BUSINESS/GENERAL',
  `description`  VARCHAR(1000) DEFAULT NULL COMMENT '项目描述',
  `owner_id`     BIGINT       DEFAULT NULL COMMENT '项目负责人ID',
  `owner_name`   VARCHAR(64)  DEFAULT NULL COMMENT '负责人姓名(冗余)',
  `status`       VARCHAR(20)  NOT NULL DEFAULT 'ENABLED' COMMENT '状态: ENABLED/DISABLED/ARCHIVED',
  `issue_seq`    BIGINT       NOT NULL DEFAULT 0 COMMENT 'Issue 编号当前序号',
  `del_flag`     TINYINT      NOT NULL DEFAULT 0 COMMENT '0正常 2删除',
  `create_by`    VARCHAR(64)  DEFAULT '' COMMENT '创建者',
  `create_time`  DATETIME     DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_by`    VARCHAR(64)  DEFAULT '' COMMENT '更新者',
  `update_time`  DATETIME     DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `remark`       VARCHAR(500) DEFAULT '' COMMENT '备注',
  PRIMARY KEY (`project_id`),
  UNIQUE KEY `uk_project_key` (`project_key`),
  KEY `idx_owner` (`owner_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='JIRA 项目';

CREATE TABLE IF NOT EXISTS `jira_project_member` (
  `member_id`    BIGINT NOT NULL AUTO_INCREMENT COMMENT '成员ID',
  `project_id`   BIGINT NOT NULL COMMENT '项目ID',
  `user_id`      BIGINT NOT NULL COMMENT '用户ID',
  `role`         VARCHAR(20) NOT NULL DEFAULT 'MEMBER' COMMENT '项目角色: ADMIN/MEMBER/GUEST',
  `del_flag`     TINYINT NOT NULL DEFAULT 0 COMMENT '0正常 2删除',
  `create_by`    VARCHAR(64)  DEFAULT '' COMMENT '创建者',
  `create_time`  DATETIME     DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_by`    VARCHAR(64)  DEFAULT '' COMMENT '更新者',
  `update_time`  DATETIME     DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `remark`       VARCHAR(500) DEFAULT '' COMMENT '备注',
  PRIMARY KEY (`member_id`),
  UNIQUE KEY `uk_project_user` (`project_id`, `user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='JIRA 项目成员';

CREATE TABLE IF NOT EXISTS `jira_issue_type` (
  `type_id`          BIGINT NOT NULL AUTO_INCREMENT COMMENT '类型ID',
  `project_id`       BIGINT NOT NULL COMMENT '项目ID',
  `name`             VARCHAR(50) NOT NULL COMMENT '类型名称: 故事/任务/缺陷/史诗等',
  `icon`             VARCHAR(50)  DEFAULT NULL COMMENT '图标',
  `color`            VARCHAR(20)  DEFAULT NULL COMMENT '颜色',
  `enable_subtask`   TINYINT NOT NULL DEFAULT 1 COMMENT '是否允许子任务 0/1',
  `enabled`          TINYINT NOT NULL DEFAULT 1 COMMENT '是否启用 0/1',
  `sort`             INT NOT NULL DEFAULT 0 COMMENT '排序',
  `del_flag`         TINYINT NOT NULL DEFAULT 0 COMMENT '0正常 2删除',
  `create_by`        VARCHAR(64)  DEFAULT '' COMMENT '创建者',
  `create_time`      DATETIME     DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_by`        VARCHAR(64)  DEFAULT '' COMMENT '更新者',
  `update_time`      DATETIME     DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `remark`           VARCHAR(500) DEFAULT '' COMMENT '备注',
  PRIMARY KEY (`type_id`),
  KEY `idx_jit_project` (`project_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='JIRA Issue 类型';

CREATE TABLE IF NOT EXISTS `jira_status` (
  `status_id`    BIGINT NOT NULL AUTO_INCREMENT COMMENT '状态ID',
  `project_id`   BIGINT NOT NULL COMMENT '项目ID',
  `name`         VARCHAR(50) NOT NULL COMMENT '状态名称',
  `category`     VARCHAR(10) NOT NULL DEFAULT 'TODO' COMMENT '状态类别: TODO/DOING/DONE',
  `sort`         INT NOT NULL DEFAULT 0 COMMENT '排序',
  `del_flag`     TINYINT NOT NULL DEFAULT 0 COMMENT '0正常 2删除',
  `create_by`    VARCHAR(64)  DEFAULT '' COMMENT '创建者',
  `create_time`  DATETIME     DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_by`    VARCHAR(64)  DEFAULT '' COMMENT '更新者',
  `update_time`  DATETIME     DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `remark`       VARCHAR(500) DEFAULT '' COMMENT '备注',
  PRIMARY KEY (`status_id`),
  KEY `idx_js_project` (`project_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='JIRA Issue 状态';

CREATE TABLE IF NOT EXISTS `jira_transition` (
  `transition_id`   BIGINT NOT NULL AUTO_INCREMENT COMMENT '转迁规则ID',
  `project_id`      BIGINT NOT NULL COMMENT '项目ID',
  `from_status_id`  BIGINT NOT NULL COMMENT '起始状态ID',
  `to_status_id`    BIGINT NOT NULL COMMENT '目标状态ID',
  `name`            VARCHAR(100) DEFAULT NULL COMMENT '转迁名称',
  `allowed_roles`   VARCHAR(200) DEFAULT NULL COMMENT '允许执行的项目角色(逗号分隔,空=不限)',
  `condition_expr`  VARCHAR(500) DEFAULT NULL COMMENT '条件表达式(白名单字段+有限运算符)',
  `required_fields` VARCHAR(500) DEFAULT NULL COMMENT '必填字段JSON数组,如 ["assignee_id","priority"]',
  `workflow_def_id` BIGINT DEFAULT NULL COMMENT '转迁成功后异步触发的工作流定义ID(可空)',
  `sort`            INT NOT NULL DEFAULT 0 COMMENT '排序',
  `del_flag`        TINYINT NOT NULL DEFAULT 0 COMMENT '0正常 2删除',
  `create_by`       VARCHAR(64)  DEFAULT '' COMMENT '创建者',
  `create_time`     DATETIME     DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_by`       VARCHAR(64)  DEFAULT '' COMMENT '更新者',
  `update_time`     DATETIME     DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `remark`          VARCHAR(500) DEFAULT '' COMMENT '备注',
  PRIMARY KEY (`transition_id`),
  KEY `idx_jt_project` (`project_id`),
  KEY `idx_jt_from` (`from_status_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='JIRA 状态转迁规则';

CREATE TABLE IF NOT EXISTS `jira_epic` (
  `epic_id`      BIGINT NOT NULL AUTO_INCREMENT COMMENT 'Epic ID',
  `project_id`   BIGINT NOT NULL COMMENT '项目ID',
  `name`         VARCHAR(200) NOT NULL COMMENT 'Epic 名称',
  `color`        VARCHAR(20)  DEFAULT NULL COMMENT '颜色',
  `status`       VARCHAR(20)  NOT NULL DEFAULT 'OPEN' COMMENT '状态: OPEN/CLOSED',
  `done`         TINYINT NOT NULL DEFAULT 0 COMMENT '是否完成 0/1',
  `del_flag`     TINYINT NOT NULL DEFAULT 0 COMMENT '0正常 2删除',
  `create_by`    VARCHAR(64)  DEFAULT '' COMMENT '创建者',
  `create_time`  DATETIME     DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_by`    VARCHAR(64)  DEFAULT '' COMMENT '更新者',
  `update_time`  DATETIME     DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `remark`       VARCHAR(500) DEFAULT '' COMMENT '备注',
  PRIMARY KEY (`epic_id`),
  KEY `idx_je_project` (`project_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='JIRA Epic';

CREATE TABLE IF NOT EXISTS `jira_issue` (
  `issue_id`            BIGINT NOT NULL AUTO_INCREMENT COMMENT 'Issue ID',
  `issue_no`            VARCHAR(32)  NOT NULL COMMENT 'Issue 编号(KEY-n,全局唯一)',
  `project_id`          BIGINT NOT NULL COMMENT '项目ID',
  `issue_type_id`       BIGINT NOT NULL COMMENT 'Issue 类型ID',
  `status_id`           BIGINT NOT NULL COMMENT '状态ID',
  `title`               VARCHAR(200) NOT NULL COMMENT '标题',
  `description`         MEDIUMTEXT   COMMENT 'Markdown 描述',
  `epic_id`             BIGINT       DEFAULT NULL COMMENT '所属 Epic',
  `parent_id`           BIGINT       DEFAULT 0 COMMENT '父 Issue ID(子任务用,0=顶级)',
  `assignee_id`         BIGINT       DEFAULT NULL COMMENT '经办人ID',
  `assignee_name`       VARCHAR(64)  DEFAULT NULL COMMENT '经办人姓名(冗余)',
  `reporter_id`         BIGINT       DEFAULT NULL COMMENT '报告人ID',
  `priority`            VARCHAR(20)  NOT NULL DEFAULT 'MEDIUM' COMMENT '优先级: HIGHEST/HIGH/MEDIUM/LOW/LOWEST',
  `label_ids`           VARCHAR(500) DEFAULT NULL COMMENT '标签ID(逗号分隔)',
  `component_id`        BIGINT       DEFAULT NULL COMMENT '组件ID',
  `sprint_id`           BIGINT       DEFAULT NULL COMMENT '所属 Sprint',
  `fix_version_ids`     VARCHAR(200) DEFAULT NULL COMMENT '修复版本ID(逗号分隔)',
  `affected_version_ids` VARCHAR(200) DEFAULT NULL COMMENT '影响版本ID(逗号分隔)',
  `estimate_hours`      DECIMAL(6,1) DEFAULT NULL COMMENT '预估工时(小时)',
  `remaining_hours`     DECIMAL(6,1) DEFAULT NULL COMMENT '剩余工时(小时)',
  `start_date`          DATE         DEFAULT NULL COMMENT '计划开始日期',
  `due_date`            DATE         DEFAULT NULL COMMENT '计划截止日期',
  `finish_time`         DATETIME     DEFAULT NULL COMMENT '完成时间',
  `backlog_rank`        DOUBLE       DEFAULT NULL COMMENT 'Backlog 排序键',
  `sprint_rank`         DOUBLE       DEFAULT NULL COMMENT 'Sprint/看板内排序键',
  `work_task_id`        BIGINT       DEFAULT NULL COMMENT '桥接的 work_task ID(可空,单关联)',
  `del_flag`            TINYINT NOT NULL DEFAULT 0 COMMENT '0正常 2删除',
  `create_by`           VARCHAR(64)  DEFAULT '' COMMENT '创建者',
  `create_time`         DATETIME     DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_by`           VARCHAR(64)  DEFAULT '' COMMENT '更新者',
  `update_time`         DATETIME     DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `remark`              VARCHAR(500) DEFAULT '' COMMENT '备注',
  PRIMARY KEY (`issue_id`),
  UNIQUE KEY `uk_issue_no` (`issue_no`),
  KEY `idx_ji_project` (`project_id`),
  KEY `idx_ji_assignee` (`assignee_id`),
  KEY `idx_ji_sprint` (`sprint_id`),
  KEY `idx_ji_status` (`status_id`),
  KEY `idx_ji_due` (`due_date`),
  KEY `idx_ji_parent` (`parent_id`),
  KEY `idx_ji_epic` (`epic_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='JIRA Issue';

CREATE TABLE IF NOT EXISTS `jira_issue_link` (
  `link_id`      BIGINT NOT NULL AUTO_INCREMENT COMMENT '关联ID',
  `from_issue_id` BIGINT NOT NULL COMMENT '发起方 Issue ID',
  `to_issue_id`  BIGINT NOT NULL COMMENT '目标方 Issue ID',
  `link_type`    VARCHAR(20) NOT NULL COMMENT '关联类型: BLOCKS/DUPLICATES/RELATES',
  `del_flag`     TINYINT NOT NULL DEFAULT 0 COMMENT '0正常 2删除',
  `create_by`    VARCHAR(64)  DEFAULT '' COMMENT '创建者',
  `create_time`  DATETIME     DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_by`    VARCHAR(64)  DEFAULT '' COMMENT '更新者',
  `update_time`  DATETIME     DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `remark`       VARCHAR(500) DEFAULT '' COMMENT '备注',
  PRIMARY KEY (`link_id`),
  UNIQUE KEY `uk_link` (`from_issue_id`, `to_issue_id`, `link_type`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='JIRA Issue 关联';

CREATE TABLE IF NOT EXISTS `jira_label` (
  `label_id`     BIGINT NOT NULL AUTO_INCREMENT COMMENT '标签ID',
  `project_id`   BIGINT NOT NULL COMMENT '项目ID',
  `name`         VARCHAR(50) NOT NULL COMMENT '标签名称',
  `color`        VARCHAR(20) DEFAULT NULL COMMENT '颜色',
  `del_flag`     TINYINT NOT NULL DEFAULT 0 COMMENT '0正常 2删除',
  `create_by`    VARCHAR(64)  DEFAULT '' COMMENT '创建者',
  `create_time`  DATETIME     DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_by`    VARCHAR(64)  DEFAULT '' COMMENT '更新者',
  `update_time`  DATETIME     DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `remark`       VARCHAR(500) DEFAULT '' COMMENT '备注',
  PRIMARY KEY (`label_id`),
  UNIQUE KEY `uk_label_project_name` (`project_id`, `name`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='JIRA 标签';

CREATE TABLE IF NOT EXISTS `jira_component` (
  `component_id`        BIGINT NOT NULL AUTO_INCREMENT COMMENT '组件ID',
  `project_id`          BIGINT NOT NULL COMMENT '项目ID',
  `name`                VARCHAR(100) NOT NULL COMMENT '组件名称',
  `description`         VARCHAR(500) DEFAULT NULL COMMENT '组件描述',
  `default_assignee_id` BIGINT       DEFAULT NULL COMMENT '默认经办人ID',
  `del_flag`            TINYINT NOT NULL DEFAULT 0 COMMENT '0正常 2删除',
  `create_by`           VARCHAR(64)  DEFAULT '' COMMENT '创建者',
  `create_time`         DATETIME     DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_by`           VARCHAR(64)  DEFAULT '' COMMENT '更新者',
  `update_time`         DATETIME     DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `remark`              VARCHAR(500) DEFAULT '' COMMENT '备注',
  PRIMARY KEY (`component_id`),
  KEY `idx_jc_project` (`project_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='JIRA 组件';

CREATE TABLE IF NOT EXISTS `jira_field` (
  `field_id`     BIGINT NOT NULL AUTO_INCREMENT COMMENT '字段ID',
  `field_key`    VARCHAR(50)  NOT NULL COMMENT '字段键(全局唯一)',
  `name`         VARCHAR(100) NOT NULL COMMENT '字段名称',
  `field_type`   VARCHAR(20)  NOT NULL COMMENT '类型: TEXT/NUMBER/DATE/SELECT/MULTI_SELECT/USER',
  `description`  VARCHAR(500) DEFAULT NULL COMMENT '说明',
  `enabled`      TINYINT NOT NULL DEFAULT 1 COMMENT '是否启用 0/1',
  `del_flag`     TINYINT NOT NULL DEFAULT 0 COMMENT '0正常 2删除',
  `create_by`    VARCHAR(64)  DEFAULT '' COMMENT '创建者',
  `create_time`  DATETIME     DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_by`    VARCHAR(64)  DEFAULT '' COMMENT '更新者',
  `update_time`  DATETIME     DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `remark`       VARCHAR(500) DEFAULT '' COMMENT '备注',
  PRIMARY KEY (`field_id`),
  UNIQUE KEY `uk_field_key` (`field_key`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='JIRA 自定义字段';

CREATE TABLE IF NOT EXISTS `jira_field_option` (
  `option_id`    BIGINT NOT NULL AUTO_INCREMENT COMMENT '选项ID',
  `field_id`     BIGINT NOT NULL COMMENT '字段ID',
  `project_id`   BIGINT      DEFAULT NULL COMMENT '项目ID(NULL=全局选项)',
  `value`        VARCHAR(100) NOT NULL COMMENT '选项值',
  `sort`         INT NOT NULL DEFAULT 0 COMMENT '排序',
  `del_flag`     TINYINT NOT NULL DEFAULT 0 COMMENT '0正常 2删除',
  `create_by`    VARCHAR(64)  DEFAULT '' COMMENT '创建者',
  `create_time`  DATETIME     DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_by`    VARCHAR(64)  DEFAULT '' COMMENT '更新者',
  `update_time`  DATETIME     DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `remark`       VARCHAR(500) DEFAULT '' COMMENT '备注',
  PRIMARY KEY (`option_id`),
  KEY `idx_jfo_field` (`field_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='JIRA 字段选项';

CREATE TABLE IF NOT EXISTS `jira_field_binding` (
  `binding_id`     BIGINT NOT NULL AUTO_INCREMENT COMMENT '绑定ID',
  `field_id`       BIGINT NOT NULL COMMENT '字段ID',
  `project_id`     BIGINT NOT NULL COMMENT '项目ID',
  `issue_type_id`  BIGINT NOT NULL COMMENT 'Issue 类型ID',
  `required`       TINYINT NOT NULL DEFAULT 0 COMMENT '是否必填 0/1',
  `default_value`  VARCHAR(500) DEFAULT NULL COMMENT '默认值',
  `del_flag`       TINYINT NOT NULL DEFAULT 0 COMMENT '0正常 2删除',
  `create_by`      VARCHAR(64)  DEFAULT '' COMMENT '创建者',
  `create_time`    DATETIME     DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_by`      VARCHAR(64)  DEFAULT '' COMMENT '更新者',
  `update_time`    DATETIME     DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `remark`         VARCHAR(500) DEFAULT '' COMMENT '备注',
  PRIMARY KEY (`binding_id`),
  UNIQUE KEY `uk_binding` (`field_id`, `project_id`, `issue_type_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='JIRA 字段与 Issue 类型绑定';

CREATE TABLE IF NOT EXISTS `jira_field_value` (
  `value_id`      BIGINT NOT NULL AUTO_INCREMENT COMMENT '值ID',
  `issue_id`      BIGINT NOT NULL COMMENT 'Issue ID',
  `field_id`      BIGINT NOT NULL COMMENT '字段ID',
  `val_text`      VARCHAR(1000) DEFAULT NULL COMMENT '文本值',
  `val_num`       DECIMAL(20,4) DEFAULT NULL COMMENT '数字值',
  `val_date`      DATE         DEFAULT NULL COMMENT '日期值',
  `val_user_id`   BIGINT       DEFAULT NULL COMMENT '人员值(用户ID)',
  `val_option_ids` VARCHAR(500) DEFAULT NULL COMMENT '选项值ID(逗号分隔,单选/多选)',
  `del_flag`      TINYINT NOT NULL DEFAULT 0 COMMENT '0正常 2删除',
  `create_by`     VARCHAR(64)  DEFAULT '' COMMENT '创建者',
  `create_time`   DATETIME     DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_by`     VARCHAR(64)  DEFAULT '' COMMENT '更新者',
  `update_time`   DATETIME     DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `remark`        VARCHAR(500) DEFAULT '' COMMENT '备注',
  PRIMARY KEY (`value_id`),
  UNIQUE KEY `uk_field_value` (`issue_id`, `field_id`),
  KEY `idx_jfv_num` (`field_id`, `val_num`),
  KEY `idx_jfv_date` (`field_id`, `val_date`),
  KEY `idx_jfv_text` (`field_id`, `val_text`(191))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='JIRA 字段值';

CREATE TABLE IF NOT EXISTS `jira_filter` (
  `filter_id`    BIGINT NOT NULL AUTO_INCREMENT COMMENT '筛选器ID',
  `name`         VARCHAR(100) NOT NULL COMMENT '筛选器名称',
  `jql`          VARCHAR(2000) NOT NULL COMMENT 'JQL 语句',
  `shared`       TINYINT NOT NULL DEFAULT 0 COMMENT '是否共享 0/1',
  `del_flag`     TINYINT NOT NULL DEFAULT 0 COMMENT '0正常 2删除',
  `create_by`    VARCHAR(64)  DEFAULT '' COMMENT '创建者(拥有者)',
  `create_time`  DATETIME     DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_by`    VARCHAR(64)  DEFAULT '' COMMENT '更新者',
  `update_time`  DATETIME     DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `remark`       VARCHAR(500) DEFAULT '' COMMENT '备注',
  PRIMARY KEY (`filter_id`),
  KEY `idx_jf_owner` (`create_by`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='JIRA 保存的筛选器';

CREATE TABLE IF NOT EXISTS `jira_sprint` (
  `sprint_id`    BIGINT NOT NULL AUTO_INCREMENT COMMENT 'Sprint ID',
  `project_id`   BIGINT NOT NULL COMMENT '项目ID',
  `name`         VARCHAR(100) NOT NULL COMMENT 'Sprint 名称',
  `goal`         VARCHAR(1000) DEFAULT NULL COMMENT 'Sprint 目标',
  `start_date`   DATE DEFAULT NULL COMMENT '开始日期',
  `end_date`     DATE DEFAULT NULL COMMENT '结束日期',
  `status`       VARCHAR(20) NOT NULL DEFAULT 'PLANNED' COMMENT '状态: PLANNED/ACTIVE/CLOSED',
  `closed_at`    DATETIME DEFAULT NULL COMMENT '关闭时间',
  `summary_md`   MEDIUMTEXT COMMENT 'AI 总结(Markdown)',
  `del_flag`     TINYINT NOT NULL DEFAULT 0 COMMENT '0正常 2删除',
  `create_by`    VARCHAR(64)  DEFAULT '' COMMENT '创建者',
  `create_time`  DATETIME     DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_by`    VARCHAR(64)  DEFAULT '' COMMENT '更新者',
  `update_time`  DATETIME     DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `remark`       VARCHAR(500) DEFAULT '' COMMENT '备注',
  PRIMARY KEY (`sprint_id`),
  KEY `idx_jsp_project` (`project_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='JIRA Sprint';

CREATE TABLE IF NOT EXISTS `jira_board` (
  `board_id`     BIGINT NOT NULL AUTO_INCREMENT COMMENT '看板ID',
  `project_id`   BIGINT NOT NULL COMMENT '项目ID',
  `name`         VARCHAR(100) NOT NULL COMMENT '看板名称',
  `type`         VARCHAR(10) NOT NULL DEFAULT 'SCRUM' COMMENT '看板类型: SCRUM/KANBAN',
  `swimlane`     VARCHAR(20) NOT NULL DEFAULT 'NONE' COMMENT '泳道: NONE/ASSIGNEE/EPIC/PRIORITY/TYPE',
  `del_flag`     TINYINT NOT NULL DEFAULT 0 COMMENT '0正常 2删除',
  `create_by`    VARCHAR(64)  DEFAULT '' COMMENT '创建者',
  `create_time`  DATETIME     DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_by`    VARCHAR(64)  DEFAULT '' COMMENT '更新者',
  `update_time`  DATETIME     DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `remark`       VARCHAR(500) DEFAULT '' COMMENT '备注',
  PRIMARY KEY (`board_id`),
  KEY `idx_jb_project` (`project_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='JIRA 看板';

CREATE TABLE IF NOT EXISTS `jira_board_column` (
  `column_id`    BIGINT NOT NULL AUTO_INCREMENT COMMENT '列ID',
  `board_id`     BIGINT NOT NULL COMMENT '看板ID',
  `status_id`    BIGINT NOT NULL COMMENT '映射的 Issue 状态ID',
  `name`         VARCHAR(50) NOT NULL COMMENT '列名',
  `wip_limit`    INT DEFAULT NULL COMMENT 'WIP 数量上限(NULL=不限)',
  `sort`         INT NOT NULL DEFAULT 0 COMMENT '排序',
  `del_flag`     TINYINT NOT NULL DEFAULT 0 COMMENT '0正常 2删除',
  `create_by`    VARCHAR(64)  DEFAULT '' COMMENT '创建者',
  `create_time`  DATETIME     DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_by`    VARCHAR(64)  DEFAULT '' COMMENT '更新者',
  `update_time`  DATETIME     DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `remark`       VARCHAR(500) DEFAULT '' COMMENT '备注',
  PRIMARY KEY (`column_id`),
  KEY `idx_jbc_board` (`board_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='JIRA 看板列';

CREATE TABLE IF NOT EXISTS `jira_comment` (
  `comment_id`   BIGINT NOT NULL AUTO_INCREMENT COMMENT '评论ID',
  `issue_id`     BIGINT NOT NULL COMMENT 'Issue ID',
  `content`      MEDIUMTEXT NOT NULL COMMENT '评论内容(Markdown)',
  `mentions`     VARCHAR(200) DEFAULT NULL COMMENT '提及的用户ID(逗号分隔)',
  `edited_flag`  TINYINT NOT NULL DEFAULT 0 COMMENT '是否编辑过 0/1',
  `del_flag`     TINYINT NOT NULL DEFAULT 0 COMMENT '0正常 2删除',
  `create_by`    VARCHAR(64)  DEFAULT '' COMMENT '创建者(作者)',
  `create_time`  DATETIME     DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_by`    VARCHAR(64)  DEFAULT '' COMMENT '更新者',
  `update_time`  DATETIME     DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `remark`       VARCHAR(500) DEFAULT '' COMMENT '备注',
  PRIMARY KEY (`comment_id`),
  KEY `idx_jcm_issue` (`issue_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='JIRA Issue 评论';

CREATE TABLE IF NOT EXISTS `jira_attachment` (
  `attachment_id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '附件ID',
  `issue_id`      BIGINT NOT NULL COMMENT 'Issue ID',
  `file_name`     VARCHAR(255) NOT NULL COMMENT '原始文件名',
  `store_path`    VARCHAR(500) NOT NULL COMMENT '存储相对路径(jira/{projectId}/{issueId}/{uuid}.{ext})',
  `file_size`     BIGINT NOT NULL DEFAULT 0 COMMENT '文件大小(字节)',
  `content_type`  VARCHAR(100) DEFAULT NULL COMMENT 'MIME 类型',
  `del_flag`      TINYINT NOT NULL DEFAULT 0 COMMENT '0正常 2删除',
  `create_by`     VARCHAR(64)  DEFAULT '' COMMENT '上传者',
  `create_time`   DATETIME     DEFAULT CURRENT_TIMESTAMP COMMENT '上传时间',
  `update_by`     VARCHAR(64)  DEFAULT '' COMMENT '更新者',
  `update_time`   DATETIME     DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `remark`        VARCHAR(500) DEFAULT '' COMMENT '备注',
  PRIMARY KEY (`attachment_id`),
  KEY `idx_jat_issue` (`issue_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='JIRA Issue 附件';

CREATE TABLE IF NOT EXISTS `jira_worklog` (
  `worklog_id`          BIGINT NOT NULL AUTO_INCREMENT COMMENT '工时记录ID',
  `issue_id`            BIGINT NOT NULL COMMENT 'Issue ID',
  `work_date`           DATE NOT NULL COMMENT '工作日期',
  `hours_spent`         DECIMAL(6,1) NOT NULL COMMENT '耗时(小时)',
  `remaining_after`     DECIMAL(6,1) DEFAULT NULL COMMENT '登记后剩余工时',
  `note`                VARCHAR(1000) DEFAULT NULL COMMENT '工作说明',
  `synced_work_log_id`  BIGINT DEFAULT NULL COMMENT '同步生成的 work_log 日志ID',
  `sync_flag`           TINYINT NOT NULL DEFAULT 0 COMMENT '是否已同步 0/1',
  `del_flag`            TINYINT NOT NULL DEFAULT 0 COMMENT '0正常 2删除',
  `create_by`           VARCHAR(64)  DEFAULT '' COMMENT '登记人',
  `create_time`         DATETIME     DEFAULT CURRENT_TIMESTAMP COMMENT '登记时间',
  `update_by`           VARCHAR(64)  DEFAULT '' COMMENT '更新者',
  `update_time`         DATETIME     DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `remark`              VARCHAR(500) DEFAULT '' COMMENT '备注',
  PRIMARY KEY (`worklog_id`),
  KEY `idx_jwl_issue` (`issue_id`),
  KEY `idx_jwl_date` (`work_date`),
  KEY `idx_jwl_user_date` (`create_by`, `work_date`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='JIRA 工时登记';

CREATE TABLE IF NOT EXISTS `jira_watcher` (
  `watcher_id`   BIGINT NOT NULL AUTO_INCREMENT COMMENT '关注ID',
  `issue_id`     BIGINT NOT NULL COMMENT 'Issue ID',
  `user_id`      BIGINT NOT NULL COMMENT '用户ID',
  `del_flag`     TINYINT NOT NULL DEFAULT 0 COMMENT '0正常 2删除',
  `create_by`    VARCHAR(64)  DEFAULT '' COMMENT '创建者',
  `create_time`  DATETIME     DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_by`    VARCHAR(64)  DEFAULT '' COMMENT '更新者',
  `update_time`  DATETIME     DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `remark`       VARCHAR(500) DEFAULT '' COMMENT '备注',
  PRIMARY KEY (`watcher_id`),
  UNIQUE KEY `uk_watcher` (`issue_id`, `user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='JIRA Issue 关注者';

CREATE TABLE IF NOT EXISTS `jira_notification` (
  `notification_id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '通知ID',
  `user_id`         BIGINT NOT NULL COMMENT '接收用户ID',
  `event_type`      VARCHAR(30) NOT NULL COMMENT '事件类型: ASSIGNED/TRANSITIONED/COMMENTED/MENTIONED/SPRINT/OVERDUE/WORKFLOW_FAIL',
  `title`           VARCHAR(200) NOT NULL COMMENT '标题',
  `content`         VARCHAR(2000) DEFAULT NULL COMMENT '内容摘要',
  `issue_no`        VARCHAR(32)  DEFAULT NULL COMMENT '相关 Issue 编号',
  `batch_ids`       TEXT         COMMENT '聚合的 Issue 编号列表(逗号分隔)',
  `read_flag`       TINYINT NOT NULL DEFAULT 0 COMMENT '已读 0/1',
  `del_flag`        TINYINT NOT NULL DEFAULT 0 COMMENT '0正常 2删除',
  `create_by`       VARCHAR(64)  DEFAULT '' COMMENT '创建者',
  `create_time`     DATETIME     DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_by`       VARCHAR(64)  DEFAULT '' COMMENT '更新者',
  `update_time`     DATETIME     DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `remark`          VARCHAR(500) DEFAULT '' COMMENT '备注',
  PRIMARY KEY (`notification_id`),
  KEY `idx_jn_user_read` (`user_id`, `read_flag`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='JIRA 站内通知';

CREATE TABLE IF NOT EXISTS `jira_change_history` (
  `history_id`   BIGINT NOT NULL AUTO_INCREMENT COMMENT '历史ID',
  `issue_id`     BIGINT NOT NULL COMMENT 'Issue ID',
  `field_name`   VARCHAR(50) NOT NULL COMMENT '字段名',
  `old_value`    VARCHAR(2000) DEFAULT NULL COMMENT '旧值',
  `new_value`    VARCHAR(2000) DEFAULT NULL COMMENT '新值',
  `operator`     VARCHAR(64)  DEFAULT NULL COMMENT '操作人',
  `source`       VARCHAR(20) NOT NULL DEFAULT 'LIST' COMMENT '来源: LIST/BOARD/BULK/AUTOMATION/IMPORT',
  `del_flag`     TINYINT NOT NULL DEFAULT 0 COMMENT '0正常 2删除',
  `create_by`    VARCHAR(64)  DEFAULT '' COMMENT '创建者',
  `create_time`  DATETIME     DEFAULT CURRENT_TIMESTAMP COMMENT '操作时间',
  `update_by`    VARCHAR(64)  DEFAULT '' COMMENT '更新者',
  `update_time`  DATETIME     DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `remark`       VARCHAR(500) DEFAULT '' COMMENT '备注',
  PRIMARY KEY (`history_id`),
  KEY `idx_jch_issue` (`issue_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='JIRA Issue 变更历史';

CREATE TABLE IF NOT EXISTS `jira_automation_rule` (
  `rule_id`       BIGINT NOT NULL AUTO_INCREMENT COMMENT '规则ID',
  `project_id`    BIGINT NOT NULL COMMENT '项目ID',
  `name`          VARCHAR(100) NOT NULL COMMENT '规则名称',
  `trigger`       VARCHAR(30) NOT NULL COMMENT '触发器: CREATED/TRANSITIONED/ASSIGNED/COMMENTED',
  `condition_json` VARCHAR(2000) DEFAULT NULL COMMENT '触发条件(JSON)',
  `action_json`   VARCHAR(2000) NOT NULL COMMENT '动作(JSON): set_field/transition/notify/webhook',
  `enabled`       TINYINT NOT NULL DEFAULT 1 COMMENT '是否启用 0/1',
  `del_flag`      TINYINT NOT NULL DEFAULT 0 COMMENT '0正常 2删除',
  `create_by`     VARCHAR(64)  DEFAULT '' COMMENT '创建者',
  `create_time`   DATETIME     DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_by`     VARCHAR(64)  DEFAULT '' COMMENT '更新者',
  `update_time`   DATETIME     DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `remark`        VARCHAR(500) DEFAULT '' COMMENT '备注',
  PRIMARY KEY (`rule_id`),
  KEY `idx_jar_project` (`project_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='JIRA 自动化规则';

CREATE TABLE IF NOT EXISTS `jira_version` (
  `version_id`   BIGINT NOT NULL AUTO_INCREMENT COMMENT '版本ID',
  `project_id`   BIGINT NOT NULL COMMENT '项目ID',
  `name`         VARCHAR(100) NOT NULL COMMENT '版本名称',
  `release_date` DATE DEFAULT NULL COMMENT '发布日期',
  `description`  VARCHAR(2000) DEFAULT NULL COMMENT '版本描述',
  `status`       VARCHAR(20) NOT NULL DEFAULT 'UNRELEASED' COMMENT '状态: UNRELEASED/RELEASED/ARCHIVED',
  `released_at`  DATETIME DEFAULT NULL COMMENT '发布时间',
  `notes_md`     MEDIUMTEXT COMMENT '发布说明(Markdown)',
  `del_flag`     TINYINT NOT NULL DEFAULT 0 COMMENT '0正常 2删除',
  `create_by`    VARCHAR(64)  DEFAULT '' COMMENT '创建者',
  `create_time`  DATETIME     DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_by`    VARCHAR(64)  DEFAULT '' COMMENT '更新者',
  `update_time`  DATETIME     DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `remark`       VARCHAR(500) DEFAULT '' COMMENT '备注',
  PRIMARY KEY (`version_id`),
  KEY `idx_jv_project` (`project_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='JIRA 版本';

CREATE TABLE IF NOT EXISTS `jira_webhook` (
  `webhook_id`   BIGINT NOT NULL AUTO_INCREMENT COMMENT 'Webhook ID',
  `project_id`   BIGINT NOT NULL COMMENT '项目ID',
  `url`          VARCHAR(500) NOT NULL COMMENT '推送地址',
  `secret`       VARCHAR(100) DEFAULT NULL COMMENT '签名密钥',
  `events`       VARCHAR(200) NOT NULL COMMENT '订阅事件(逗号分隔)',
  `enabled`      TINYINT NOT NULL DEFAULT 1 COMMENT '是否启用 0/1',
  `del_flag`     TINYINT NOT NULL DEFAULT 0 COMMENT '0正常 2删除',
  `create_by`    VARCHAR(64)  DEFAULT '' COMMENT '创建者',
  `create_time`  DATETIME     DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_by`    VARCHAR(64)  DEFAULT '' COMMENT '更新者',
  `update_time`  DATETIME     DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `remark`       VARCHAR(500) DEFAULT '' COMMENT '备注',
  PRIMARY KEY (`webhook_id`),
  KEY `idx_jw_project` (`project_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='JIRA Webhook';

CREATE TABLE IF NOT EXISTS `jira_webhook_log` (
  `log_id`       BIGINT NOT NULL AUTO_INCREMENT COMMENT '投递日志ID',
  `webhook_id`   BIGINT NOT NULL COMMENT 'Webhook ID',
  `event`        VARCHAR(30) NOT NULL COMMENT '事件类型',
  `payload`      VARCHAR(2000) DEFAULT NULL COMMENT '请求体摘要',
  `status`       VARCHAR(10) NOT NULL DEFAULT 'FAILED' COMMENT '投递状态: SUCCESS/FAILED',
  `retry_count`  INT NOT NULL DEFAULT 0 COMMENT '已重试次数',
  `last_error`   VARCHAR(500) DEFAULT NULL COMMENT '最后错误',
  `del_flag`     TINYINT NOT NULL DEFAULT 0 COMMENT '0正常 2删除',
  `create_by`    VARCHAR(64)  DEFAULT '' COMMENT '创建者',
  `create_time`  DATETIME     DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_by`    VARCHAR(64)  DEFAULT '' COMMENT '更新者',
  `update_time`  DATETIME     DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `remark`       VARCHAR(500) DEFAULT '' COMMENT '备注',
  PRIMARY KEY (`log_id`),
  KEY `idx_jwl_webhook` (`webhook_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='JIRA Webhook 投递日志';

-- ------------------------------------------------------------
-- 2. 菜单与按钮权限（幂等：先清理本模块 ID 段再插入）
--    目录 800；菜单 8000-8010；按钮 80100 起
--    注意清理范围必须避开 init-permissions.sql 的按钮段(1000-5023)
--    与 skill(6000+)/knowledge(7000+) 段，故拆为三个不相交区段。
-- ------------------------------------------------------------

DELETE FROM sys_role_menu WHERE menu_id BETWEEN 800 AND 899 OR menu_id BETWEEN 8000 AND 8999 OR menu_id BETWEEN 80100 AND 80199;
DELETE FROM sys_menu WHERE menu_id BETWEEN 800 AND 899 OR menu_id BETWEEN 8000 AND 8999 OR menu_id BETWEEN 80100 AND 80199;

INSERT INTO sys_menu (menu_id, menu_name, parent_id, order_num, path, component, menu_type, visible, status, perms, icon, remark, create_by)
VALUES
  (800,  'JIRA项目管理', 0,   8, '/jira',   NULL,                      'M', 0, 0, '',                   'Ticket',       'JIRA 项目管理目录', 'admin'),
  (8000, '项目管理',     800, 1, 'project', 'jira/project/index',      'C', 0, 0, 'jira:project:list',  'Folder',       'JIRA 项目管理',     'admin'),
  (8001, 'Issue列表',    800, 2, 'issue',   'jira/issue/list/index',   'C', 0, 0, 'jira:issue:list',    'List',         'Issue 列表与筛选',  'admin'),
  (8002, '看板',         800, 3, 'board',   'jira/board/index',        'C', 0, 0, 'jira:board:list',    'Grid',         'Scrum/Kanban 看板', 'admin'),
  (8003, 'Backlog',      800, 4, 'backlog', 'jira/backlog/index',      'C', 0, 0, 'jira:board:list',    'Tickets',      'Backlog 与 Sprint', 'admin'),
  (8004, 'Epic面板',     800, 5, 'epic',    'jira/epic/index',         'C', 0, 0, 'jira:board:list',    'Collection',   'Epic 视图',         'admin'),
  (8005, '版本发布',     800, 6, 'release', 'jira/release/index',      'C', 0, 0, 'jira:release:list',  'Box',          '版本与发布说明',    'admin'),
  (8006, '路线图',       800, 7, 'roadmap', 'jira/roadmap/index',      'C', 0, 0, 'jira:release:list',  'DataLine',     '路线图时间线',      'admin'),
  (8007, '项目报表',     800, 8, 'report',  'jira/report/index',       'C', 0, 0, 'jira:report:list',   'DataAnalysis', '仪表盘与图表',      'admin'),
  (8008, '工时报表',     800, 9, 'worklog', 'jira/worklog/index',      'C', 0, 0, 'jira:worklog:list',  'Timer',        '工时登记与报表',    'admin'),
  (8009, '通知中心',     800, 10, 'notify', 'jira/notify/index',       'C', 0, 0, 'jira:notify:list',   'Bell',         '站内通知',          'admin'),
  (8010, '项目设置',     800, 11, 'setting', 'jira/setting/index',     'C', 0, 0, 'jira:field:list',    'Setting',      '字段/流程/自动化',  'admin');

INSERT INTO sys_menu (menu_id, menu_name, parent_id, order_num, menu_type, visible, status, perms, remark, create_by)
VALUES
  -- 项目管理按钮
  (80100, '项目查询', 8000, 1, 'F', 1, 0, 'jira:project:list',   '', 'admin'),
  (80101, '项目新增', 8000, 2, 'F', 1, 0, 'jira:project:add',    '', 'admin'),
  (80102, '项目修改', 8000, 3, 'F', 1, 0, 'jira:project:edit',   '', 'admin'),
  (80103, '项目删除', 8000, 4, 'F', 1, 0, 'jira:project:remove', '', 'admin'),
  -- Issue 按钮
  (80110, 'Issue查询',  8001, 1, 'F', 1, 0, 'jira:issue:list',   '', 'admin'),
  (80111, 'Issue新增',  8001, 2, 'F', 1, 0, 'jira:issue:add',    '', 'admin'),
  (80112, 'Issue修改',  8001, 3, 'F', 1, 0, 'jira:issue:edit',   '', 'admin'),
  (80113, 'Issue删除',  8001, 4, 'F', 1, 0, 'jira:issue:remove', '', 'admin'),
  (80114, 'Issue导入',  8001, 5, 'F', 1, 0, 'jira:issue:import', '', 'admin'),
  (80115, 'Issue导出',  8001, 6, 'F', 1, 0, 'jira:issue:export', '', 'admin'),
  (80116, '筛选保存',   8001, 7, 'F', 1, 0, 'jira:filter:add',    '', 'admin'),
  (80117, '筛选删除',   8001, 8, 'F', 1, 0, 'jira:filter:remove', '', 'admin'),
  (80118, 'AI辅助',     8001, 9, 'F', 1, 0, 'jira:ai:run',        '', 'admin'),
  -- 敏捷按钮
  (80120, '看板查询',   8002, 1, 'F', 1, 0, 'jira:board:list',    '', 'admin'),
  (80121, 'Sprint编辑', 8003, 1, 'F', 1, 0, 'jira:sprint:edit',   '', 'admin'),
  -- 版本按钮
  (80122, '版本新增',   8005, 1, 'F', 1, 0, 'jira:release:add',    '', 'admin'),
  (80123, '版本修改',   8005, 2, 'F', 1, 0, 'jira:release:edit',   '', 'admin'),
  (80124, '版本删除',   8005, 3, 'F', 1, 0, 'jira:release:remove', '', 'admin'),
  -- 评论与附件按钮
  (80130, '评论新增',   8001, 10, 'F', 1, 0, 'jira:comment:add',     '', 'admin'),
  (80131, '评论修改',   8001, 11, 'F', 1, 0, 'jira:comment:edit',    '', 'admin'),
  (80132, '评论删除',   8001, 12, 'F', 1, 0, 'jira:comment:remove',  '', 'admin'),
  (80133, '附件删除',   8001, 13, 'F', 1, 0, 'jira:attachment:remove', '', 'admin'),
  -- 工时按钮
  (80140, '工时查询', 8008, 1, 'F', 1, 0, 'jira:worklog:list',   '', 'admin'),
  (80141, '工时登记', 8008, 2, 'F', 1, 0, 'jira:worklog:edit',   '', 'admin'),
  (80142, '工时删除', 8008, 3, 'F', 1, 0, 'jira:worklog:remove', '', 'admin'),
  -- 通知按钮
  (80160, '通知查询', 8009, 1, 'F', 1, 0, 'jira:notify:list',    '', 'admin'),
  -- 设置区按钮（字段/流程/自动化/webhook）
  (80150, '字段查询', 8010, 1, 'F', 1, 0, 'jira:field:list',      '', 'admin'),
  (80151, '字段新增', 8010, 2, 'F', 1, 0, 'jira:field:add',       '', 'admin'),
  (80152, '字段修改', 8010, 3, 'F', 1, 0, 'jira:field:edit',      '', 'admin'),
  (80153, '字段删除', 8010, 4, 'F', 1, 0, 'jira:field:remove',    '', 'admin'),
  (80154, '流程规则编辑', 8010, 5, 'F', 1, 0, 'jira:workflow:edit',   '', 'admin'),
  (80155, '自动化编辑', 8010, 6, 'F', 1, 0, 'jira:automation:edit', '', 'admin'),
  (80156, 'Webhook编辑', 8010, 7, 'F', 1, 0, 'jira:webhook:edit',    '', 'admin'),
  -- 维护入口按钮（验收缺口 G1-G6 补齐；Issue 间关联复用 jira:issue:edit）
  (80170, 'Epic新增',  8004, 1, 'F', 1, 0, 'jira:epic:add',       '', 'admin'),
  (80171, 'Epic修改',  8004, 2, 'F', 1, 0, 'jira:epic:edit',      '', 'admin'),
  (80172, 'Epic删除',  8004, 3, 'F', 1, 0, 'jira:epic:remove',    '', 'admin'),
  (80173, '标签新增',  8010, 8, 'F', 1, 0, 'jira:label:add',      '', 'admin'),
  (80174, '标签修改',  8010, 9, 'F', 1, 0, 'jira:label:edit',     '', 'admin'),
  (80175, '标签删除',  8010, 10, 'F', 1, 0, 'jira:label:remove',  '', 'admin'),
  (80176, '组件新增',  8010, 11, 'F', 1, 0, 'jira:component:add', '', 'admin'),
  (80177, '组件修改',  8010, 12, 'F', 1, 0, 'jira:component:edit','', 'admin'),
  (80178, '组件删除',  8010, 13, 'F', 1, 0, 'jira:component:remove', '', 'admin'),
  (80179, '类型新增',  8010, 14, 'F', 1, 0, 'jira:type:add',      '', 'admin'),
  (80180, '类型修改',  8010, 15, 'F', 1, 0, 'jira:type:edit',     '', 'admin'),
  (80181, '类型删除',  8010, 16, 'F', 1, 0, 'jira:type:remove',   '', 'admin'),
  (80182, '状态新增',  8010, 17, 'F', 1, 0, 'jira:status:add',    '', 'admin'),
  (80183, '状态修改',  8010, 18, 'F', 1, 0, 'jira:status:edit',   '', 'admin'),
  (80184, '状态删除',  8010, 19, 'F', 1, 0, 'jira:status:remove', '', 'admin');

-- 授权：仅超级管理员（role_id=1）拥有 JIRA 全部菜单与按钮；
-- 部门主管/普通员工由管理员在【系统管理→角色管理】中按需分配。
INSERT IGNORE INTO sys_role_menu (role_id, menu_id)
SELECT 1, menu_id FROM sys_menu WHERE menu_id BETWEEN 800 AND 899 OR menu_id BETWEEN 8000 AND 8999 OR menu_id BETWEEN 80100 AND 80199;

SET FOREIGN_KEY_CHECKS = 1;

-- ------------------------------------------------------------
-- 3. 回滚（手工执行，按需取消注释）
-- ------------------------------------------------------------
-- 回滚授权与菜单：
-- DELETE FROM sys_role_menu WHERE menu_id BETWEEN 800 AND 899 OR menu_id BETWEEN 8000 AND 8999 OR menu_id BETWEEN 80100 AND 80199;
-- DELETE FROM sys_menu WHERE menu_id BETWEEN 800 AND 899 OR menu_id BETWEEN 8000 AND 8999 OR menu_id BETWEEN 80100 AND 80199;
-- 回滚表（含数据）：
-- DROP TABLE IF EXISTS jira_webhook_log, jira_webhook, jira_version, jira_automation_rule,
--   jira_change_history, jira_notification, jira_watcher, jira_worklog, jira_attachment,
--   jira_comment, jira_board_column, jira_board, jira_sprint, jira_filter, jira_field_value,
--   jira_field_binding, jira_field_option, jira_field, jira_component, jira_label,
--   jira_issue_link, jira_issue, jira_epic, jira_transition, jira_status, jira_issue_type,
--   jira_project_member, jira_project;
