-- =============================================================
-- 类 JIRA 项目管理模块：建表 + 菜单 + 按钮权限
-- 独立于 work_task / work_log，不迁移既有工作管理数据。
-- 执行方式：mysql -u root -p < sql/project-management.sql
-- 可重复执行；不使用 MySQL 8 专有语法。
-- =============================================================
USE ai_platform;

-- ---------------------------- 项目表 ----------------------------
CREATE TABLE IF NOT EXISTS pm_project (
  project_id   BIGINT       NOT NULL AUTO_INCREMENT COMMENT '项目ID',
  project_key  VARCHAR(32)  NOT NULL                COMMENT '项目标识（大写字母数字，议题编号前缀）',
  project_name VARCHAR(128) NOT NULL                COMMENT '项目名称',
  description  VARCHAR(500) DEFAULT NULL            COMMENT '项目描述',
  lead_user_id BIGINT       DEFAULT NULL            COMMENT '项目负责人用户ID',
  issue_seq    BIGINT       NOT NULL DEFAULT 0      COMMENT '议题编号计数器',
  status       VARCHAR(16)  NOT NULL DEFAULT 'ACTIVE' COMMENT '项目状态 ACTIVE/ARCHIVED',
  del_flag     TINYINT      NOT NULL DEFAULT 0      COMMENT '删除标记 0存在 2删除',
  create_by    VARCHAR(64)  DEFAULT NULL,
  create_time  DATETIME     DEFAULT CURRENT_TIMESTAMP,
  update_by    VARCHAR(64)  DEFAULT NULL,
  update_time  DATETIME     DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (project_id),
  UNIQUE KEY uk_pm_project_key (project_key),
  KEY idx_pm_project_status (status, del_flag)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='项目管理-项目表';

-- -------------------------- 项目成员表 --------------------------
CREATE TABLE IF NOT EXISTS pm_project_member (
  member_id   BIGINT       NOT NULL AUTO_INCREMENT COMMENT '成员ID',
  project_id  BIGINT       NOT NULL                COMMENT '项目ID',
  user_id     BIGINT       NOT NULL                COMMENT '用户ID',
  role        VARCHAR(16)  NOT NULL DEFAULT 'MEMBER' COMMENT '项目角色 OWNER/ADMIN/MEMBER',
  del_flag    TINYINT      NOT NULL DEFAULT 0      COMMENT '删除标记 0存在 2删除',
  create_by   VARCHAR(64)  DEFAULT NULL,
  create_time DATETIME     DEFAULT CURRENT_TIMESTAMP,
  update_by   VARCHAR(64)  DEFAULT NULL,
  update_time DATETIME     DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (member_id),
  UNIQUE KEY uk_pm_member (project_id, user_id),
  KEY idx_pm_member_user (user_id, del_flag)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='项目管理-项目成员表';

-- ---------------------------- Sprint 表 -------------------------
CREATE TABLE IF NOT EXISTS pm_sprint (
  sprint_id   BIGINT       NOT NULL AUTO_INCREMENT COMMENT 'Sprint ID',
  project_id  BIGINT       NOT NULL                COMMENT '项目ID',
  sprint_name VARCHAR(128) NOT NULL                COMMENT 'Sprint 名称',
  start_date  DATE         NOT NULL                COMMENT '开始日期',
  end_date    DATE         NOT NULL                COMMENT '结束日期',
  status      VARCHAR(16)  NOT NULL DEFAULT 'PLANNED' COMMENT '状态 PLANNED/ACTIVE/COMPLETED',
  del_flag    TINYINT      NOT NULL DEFAULT 0      COMMENT '删除标记 0存在 2删除',
  create_by   VARCHAR(64)  DEFAULT NULL,
  create_time DATETIME     DEFAULT CURRENT_TIMESTAMP,
  update_by   VARCHAR(64)  DEFAULT NULL,
  update_time DATETIME     DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (sprint_id),
  KEY idx_pm_sprint_project (project_id, status, del_flag)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='项目管理-Sprint表';

-- ---------------------------- 议题表 ----------------------------
CREATE TABLE IF NOT EXISTS pm_issue (
  issue_id        BIGINT       NOT NULL AUTO_INCREMENT COMMENT '议题ID',
  project_id      BIGINT       NOT NULL                COMMENT '项目ID',
  issue_no        BIGINT       NOT NULL                COMMENT '项目内序号',
  issue_key       VARCHAR(64)  NOT NULL                COMMENT '可读编号，如 PROJ-1',
  issue_type      VARCHAR(16)  NOT NULL                COMMENT '类型 EPIC/STORY/TASK/BUG',
  summary         VARCHAR(255) NOT NULL                COMMENT '议题标题',
  description     MEDIUMTEXT                          COMMENT '议题描述',
  parent_issue_id BIGINT       DEFAULT NULL            COMMENT '父议题ID',
  sprint_id       BIGINT       DEFAULT NULL            COMMENT '所属Sprint，空表示Backlog',
  status          VARCHAR(16)  NOT NULL DEFAULT 'TODO' COMMENT '看板状态 TODO/IN_PROGRESS/IN_REVIEW/DONE',
  priority        VARCHAR(16)  NOT NULL DEFAULT 'NORMAL' COMMENT '优先级 LOW/NORMAL/HIGH/URGENT',
  severity        VARCHAR(16)  DEFAULT NULL            COMMENT '缺陷严重级别 BUG 必填',
  assignee_id     BIGINT       DEFAULT NULL            COMMENT '负责人用户ID',
  reporter_id     BIGINT       DEFAULT NULL            COMMENT '报告人用户ID',
  backlog_order   INT          NOT NULL DEFAULT 0      COMMENT 'Backlog 排序值',
  del_flag        TINYINT      NOT NULL DEFAULT 0      COMMENT '删除标记 0存在 2删除',
  create_by       VARCHAR(64)  DEFAULT NULL,
  create_time     DATETIME     DEFAULT CURRENT_TIMESTAMP,
  update_by       VARCHAR(64)  DEFAULT NULL,
  update_time     DATETIME     DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (issue_id),
  UNIQUE KEY uk_pm_issue_no (project_id, issue_no),
  UNIQUE KEY uk_pm_issue_key (issue_key),
  KEY idx_pm_issue_query (project_id, issue_type, status, assignee_id, sprint_id),
  KEY idx_pm_issue_parent (parent_issue_id),
  KEY idx_pm_issue_backlog (project_id, backlog_order)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='项目管理-议题表';

-- -------------------------- 议题关联表 --------------------------
CREATE TABLE IF NOT EXISTS pm_issue_link (
  link_id       BIGINT       NOT NULL AUTO_INCREMENT COMMENT '关联ID',
  project_id    BIGINT       NOT NULL                COMMENT '项目ID',
  from_issue_id BIGINT       NOT NULL                COMMENT '来源议题ID',
  to_issue_id   BIGINT       NOT NULL                COMMENT '目标议题ID',
  link_type     VARCHAR(16)  NOT NULL                COMMENT '关联类型 blocks/relates/duplicates',
  del_flag      TINYINT      NOT NULL DEFAULT 0      COMMENT '删除标记 0存在 2删除',
  create_by     VARCHAR(64)  DEFAULT NULL,
  create_time   DATETIME     DEFAULT CURRENT_TIMESTAMP,
  update_by     VARCHAR(64)  DEFAULT NULL,
  update_time   DATETIME     DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (link_id),
  UNIQUE KEY uk_pm_issue_link (from_issue_id, to_issue_id, link_type),
  KEY idx_pm_link_to (to_issue_id, link_type)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='项目管理-议题关联表';

-- ---------------------------- 菜单 ----------------------------
DELETE FROM sys_role_menu WHERE menu_id BETWEEN 800 AND 805 OR menu_id BETWEEN 8000 AND 8099;
DELETE FROM sys_menu WHERE menu_id BETWEEN 800 AND 805 OR menu_id BETWEEN 8000 AND 8099;

INSERT INTO sys_menu
  (menu_id, menu_name, parent_id, order_num, path, component, menu_type, visible, status, perms, icon, remark, create_by)
VALUES
  (800, '项目管理', 0, 8, '/pm', NULL, 'M', 0, 0, '', 'Tickets', '项目管理目录', 'admin'),
  (801, '项目列表', 800, 1, 'project', 'pm/project/index', 'C', 0, 0, 'pm:project:list', 'Folder', '项目列表', 'admin'),
  (802, '待办事项', 800, 2, 'backlog', 'pm/backlog/index', 'C', 0, 0, 'pm:issue:list', 'List', 'Backlog', 'admin'),
  (803, '项目看板', 800, 3, 'board', 'pm/board/index', 'C', 0, 0, 'pm:issue:list', 'Grid', '看板', 'admin'),
  (804, '迭代计划', 800, 4, 'sprint', 'pm/sprint/index', 'C', 0, 0, 'pm:sprint:list', 'Calendar', 'Sprint', 'admin'),
  (805, '议题查询', 800, 5, 'issue', 'pm/issue/index', 'C', 0, 0, 'pm:issue:list', 'Document', '议题列表', 'admin');

INSERT INTO sys_menu
  (menu_id, menu_name, parent_id, order_num, menu_type, visible, status, perms, create_by)
VALUES
  (8000, '项目查询', 801, 1, 'F', 1, 0, 'pm:project:list', 'admin'),
  (8001, '项目新增', 801, 2, 'F', 1, 0, 'pm:project:add', 'admin'),
  (8002, '项目修改', 801, 3, 'F', 1, 0, 'pm:project:edit', 'admin'),
  (8003, '项目删除', 801, 4, 'F', 1, 0, 'pm:project:remove', 'admin'),
  (8010, '议题查询', 805, 1, 'F', 1, 0, 'pm:issue:list', 'admin'),
  (8011, '议题新增', 805, 2, 'F', 1, 0, 'pm:issue:add', 'admin'),
  (8012, '议题修改', 805, 3, 'F', 1, 0, 'pm:issue:edit', 'admin'),
  (8013, '议题删除', 805, 4, 'F', 1, 0, 'pm:issue:remove', 'admin'),
  (8020, 'Sprint查询', 804, 1, 'F', 1, 0, 'pm:sprint:list', 'admin'),
  (8021, 'Sprint新增', 804, 2, 'F', 1, 0, 'pm:sprint:add', 'admin'),
  (8022, 'Sprint修改', 804, 3, 'F', 1, 0, 'pm:sprint:edit', 'admin'),
  (8023, 'Sprint完成', 804, 4, 'F', 1, 0, 'pm:sprint:complete', 'admin'),
  (8030, '议题移动', 803, 1, 'F', 1, 0, 'pm:issue:move', 'admin'),
  (8031, 'Backlog排序', 802, 1, 'F', 1, 0, 'pm:issue:reorder', 'admin'),
  (8040, '议题关联', 805, 5, 'F', 1, 0, 'pm:issue:link', 'admin');

-- 授权：超管与部门主管拥有全部；普通员工只读
INSERT INTO sys_role_menu (role_id, menu_id)
SELECT r.role_id, m.menu_id
FROM sys_role r
JOIN sys_menu m ON m.menu_id BETWEEN 800 AND 805 OR m.menu_id BETWEEN 8000 AND 8099
WHERE r.role_id IN (1, 2)
  AND NOT EXISTS (SELECT 1 FROM sys_role_menu rm WHERE rm.role_id = r.role_id AND rm.menu_id = m.menu_id);

INSERT INTO sys_role_menu (role_id, menu_id)
SELECT 3, m.menu_id
FROM sys_menu m
WHERE (m.menu_id BETWEEN 800 AND 805 OR m.menu_id IN (8000, 8010, 8020))
  AND NOT EXISTS (SELECT 1 FROM sys_role_menu rm WHERE rm.role_id = 3 AND rm.menu_id = m.menu_id);

-- ---------------------------- 校验 ----------------------------
SELECT table_name FROM information_schema.tables
WHERE table_schema = DATABASE() AND table_name LIKE 'pm\_%' ORDER BY table_name;
SELECT menu_id, menu_name, path, component, perms FROM sys_menu
WHERE menu_id BETWEEN 800 AND 805 OR menu_id BETWEEN 8000 AND 8099 ORDER BY menu_id;

-- ---------------------------- 回滚 ----------------------------
-- DROP TABLE IF EXISTS pm_issue_link;
-- DROP TABLE IF EXISTS pm_issue;
-- DROP TABLE IF EXISTS pm_sprint;
-- DROP TABLE IF EXISTS pm_project_member;
-- DROP TABLE IF EXISTS pm_project;
-- DELETE FROM sys_role_menu WHERE menu_id BETWEEN 800 AND 805 OR menu_id BETWEEN 8000 AND 8099;
-- DELETE FROM sys_menu WHERE menu_id BETWEEN 800 AND 805 OR menu_id BETWEEN 8000 AND 8099;
