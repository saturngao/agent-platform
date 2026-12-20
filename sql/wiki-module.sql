-- =============================================================
--  知识空间（Wiki）模块（wiki-module.sql）
--  菜单 ID 900 段归知识空间模块：目录 900；菜单 9000-9001；按钮 90100 起
--  建表（CREATE TABLE IF NOT EXISTS，可重复执行，不丢数据）
--  + 菜单/按钮权限（幂等：先清理 900 段再插入）
--  + 角色授权（仅超级管理员 role_id=1）
--  执行前提：已执行 schema.sql / init-permissions.sql
--  表字符集与库默认一致（utf8mb4_general_ci），避免与 sys_user 跨表字符串
--  比较时出现 collation 冲突；早期建的库可用
--  ALTER TABLE <表名> CONVERT TO CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci 对齐。
--  ⚠ 注意：init-permissions.sql 重跑会删除 menu_id >= 1000 的按钮
--    授权，其中不含本脚本（900 段独立），但重跑任何权限
--    脚本后建议补跑本脚本以确保 Wiki 菜单/授权完整。
-- =============================================================

USE ai_platform;

SET FOREIGN_KEY_CHECKS = 0;

-- ------------------------------------------------------------
-- 1. DDL
-- ------------------------------------------------------------

CREATE TABLE IF NOT EXISTS `wiki_space` (
  `space_id`      BIGINT NOT NULL AUTO_INCREMENT COMMENT '空间ID',
  `space_key`     VARCHAR(16)  NOT NULL COMMENT '空间键(全局唯一,字母数字2-16)',
  `name`          VARCHAR(100) NOT NULL COMMENT '空间名称',
  `description`   VARCHAR(1000) DEFAULT NULL COMMENT '空间描述',
  `icon`          VARCHAR(50)  DEFAULT NULL COMMENT '图标',
  `visibility`    VARCHAR(20)  NOT NULL DEFAULT 'PUBLIC' COMMENT '可见性: PUBLIC(全员可读)/PRIVATE(仅成员)',
  `jira_project_id` BIGINT     DEFAULT NULL COMMENT '关联的JIRA项目ID(可选,至多被一个空间关联)',
  `del_flag`      TINYINT      NOT NULL DEFAULT 0 COMMENT '0正常 2删除',
  `create_by`     VARCHAR(64)  DEFAULT '' COMMENT '创建者',
  `create_time`   DATETIME     DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_by`     VARCHAR(64)  DEFAULT '' COMMENT '更新者',
  `update_time`   DATETIME     DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `remark`        VARCHAR(500) DEFAULT '' COMMENT '备注',
  PRIMARY KEY (`space_id`),
  UNIQUE KEY `uk_space_key` (`space_key`),
  KEY `idx_ws_jira_project` (`jira_project_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='Wiki 知识空间';

CREATE TABLE IF NOT EXISTS `wiki_space_member` (
  `member_id`     BIGINT NOT NULL AUTO_INCREMENT COMMENT '成员ID',
  `space_id`      BIGINT NOT NULL COMMENT '空间ID',
  `user_id`       BIGINT NOT NULL COMMENT '用户ID',
  `role`          VARCHAR(20) NOT NULL DEFAULT 'MEMBER' COMMENT '空间角色: ADMIN/MEMBER/GUEST',
  `del_flag`      TINYINT NOT NULL DEFAULT 0 COMMENT '0正常 2删除',
  `create_by`     VARCHAR(64)  DEFAULT '' COMMENT '创建者',
  `create_time`   DATETIME     DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_by`     VARCHAR(64)  DEFAULT '' COMMENT '更新者',
  `update_time`   DATETIME     DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `remark`        VARCHAR(500) DEFAULT '' COMMENT '备注',
  PRIMARY KEY (`member_id`),
  UNIQUE KEY `uk_space_user` (`space_id`, `user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='Wiki 空间成员';

CREATE TABLE IF NOT EXISTS `wiki_page` (
  `page_id`       BIGINT NOT NULL AUTO_INCREMENT COMMENT '页面ID',
  `space_id`      BIGINT NOT NULL COMMENT '所属空间ID',
  `parent_id`     BIGINT       DEFAULT 0 COMMENT '父页面ID(0=根级页面)',
  `title`         VARCHAR(200) NOT NULL COMMENT '标题(1-200字符)',
  `content`       MEDIUMTEXT COMMENT '净化后的HTML内容(渲染用)',
  `content_text`  MEDIUMTEXT COMMENT '纯文本内容(搜索与检索用,服务端派生)',
  `version`       BIGINT NOT NULL DEFAULT 1 COMMENT '当前版本号(兼做乐观锁)',
  `sort`          INT NOT NULL DEFAULT 0 COMMENT '同级排序号',
  `del_flag`      TINYINT NOT NULL DEFAULT 0 COMMENT '0正常 2删除',
  `create_by`     VARCHAR(64)  DEFAULT '' COMMENT '创建者',
  `create_time`   DATETIME     DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_by`     VARCHAR(64)  DEFAULT '' COMMENT '最后编辑人',
  `update_time`   DATETIME     DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '最后编辑时间',
  `remark`        VARCHAR(500) DEFAULT '' COMMENT '备注',
  PRIMARY KEY (`page_id`),
  KEY `idx_wp_space_del` (`space_id`, `del_flag`),
  KEY `idx_wp_parent` (`parent_id`),
  KEY `idx_wp_title` (`title`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='Wiki 页面';

CREATE TABLE IF NOT EXISTS `wiki_page_version` (
  `version_id`    BIGINT NOT NULL AUTO_INCREMENT COMMENT '快照ID',
  `page_id`       BIGINT NOT NULL COMMENT '页面ID',
  `space_id`      BIGINT NOT NULL COMMENT '空间ID(冗余,级联删除效率)',
  `version`       BIGINT NOT NULL COMMENT '版本号(与页面当前版本一致,页内单调递增)',
  `title`         VARCHAR(200) NOT NULL COMMENT '版本标题',
  `content`       MEDIUMTEXT COMMENT '净化后的HTML内容快照',
  `content_text`  MEDIUMTEXT COMMENT '纯文本内容快照',
  `change_note`   VARCHAR(500) DEFAULT NULL COMMENT '修改说明(可选)',
  `del_flag`      TINYINT NOT NULL DEFAULT 0 COMMENT '0正常 2删除',
  `create_by`     VARCHAR(64)  DEFAULT '' COMMENT '编辑人',
  `create_time`   DATETIME     DEFAULT CURRENT_TIMESTAMP COMMENT '编辑时间',
  `update_by`     VARCHAR(64)  DEFAULT '' COMMENT '更新者',
  `update_time`   DATETIME     DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `remark`        VARCHAR(500) DEFAULT '' COMMENT '备注',
  PRIMARY KEY (`version_id`),
  UNIQUE KEY `uk_page_version` (`page_id`, `version`),
  KEY `idx_wpv_space` (`space_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='Wiki 页面版本快照';

CREATE TABLE IF NOT EXISTS `wiki_attachment` (
  `attachment_id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '附件ID',
  `space_id`      BIGINT NOT NULL COMMENT '所属空间ID',
  `page_id`       BIGINT NOT NULL COMMENT '所属页面ID',
  `usage_type`    VARCHAR(10) NOT NULL DEFAULT 'FILE' COMMENT '用途: INLINE(内嵌图片)/FILE(页面附件)',
  `file_name`     VARCHAR(255) NOT NULL COMMENT '原始文件名',
  `store_path`    VARCHAR(500) NOT NULL COMMENT '存储相对路径(wiki/{spaceId}/{pageId}/{uuid}.{ext})',
  `file_size`     BIGINT NOT NULL DEFAULT 0 COMMENT '文件大小(字节)',
  `content_type`  VARCHAR(100) DEFAULT NULL COMMENT 'MIME 类型',
  `del_flag`      TINYINT NOT NULL DEFAULT 0 COMMENT '0正常 2删除',
  `create_by`     VARCHAR(64)  DEFAULT '' COMMENT '上传者',
  `create_time`   DATETIME     DEFAULT CURRENT_TIMESTAMP COMMENT '上传时间',
  `update_by`     VARCHAR(64)  DEFAULT '' COMMENT '更新者',
  `update_time`   DATETIME     DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `remark`        VARCHAR(500) DEFAULT '' COMMENT '备注',
  PRIMARY KEY (`attachment_id`),
  KEY `idx_wat_page` (`page_id`),
  KEY `idx_wat_space` (`space_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='Wiki 页面附件';

-- ------------------------------------------------------------
-- 2. 菜单与按钮权限（幂等：先清理本模块 900 段再插入）
--    目录 900；菜单 9000-9001；按钮 90100 起
--    注意清理范围必须避开 init-permissions.sql 的按钮段(1000-5023)
--    与 skill(6000+)/knowledge(7000+)/jira(800+) 段，900 段与它们不相交。
-- ------------------------------------------------------------

DELETE FROM sys_role_menu WHERE menu_id BETWEEN 900 AND 999 OR menu_id BETWEEN 9000 AND 9999 OR menu_id BETWEEN 90100 AND 90199;
DELETE FROM sys_menu WHERE menu_id BETWEEN 900 AND 999 OR menu_id BETWEEN 9000 AND 9999 OR menu_id BETWEEN 90100 AND 90199;

INSERT INTO sys_menu (menu_id, menu_name, parent_id, order_num, path, component, menu_type, visible, status, perms, icon, remark, create_by)
VALUES
  (900,  '知识空间',     0,   9, '/wiki',   NULL,                  'M', 0, 0, '',                   'Collection',   '知识空间(Wiki)目录', 'admin'),
  (9000, '空间列表',     900, 1, 'space',   'wiki/space/index',    'C', 0, 0, 'wiki:space:list',    'Folder',       '知识空间列表',       'admin'),
  (9001, '空间设置',     900, 2, 'setting', 'wiki/setting/index',  'C', 1, 0, 'wiki:space:edit',    'Setting',      '空间设置(从列表进入)', 'admin');

INSERT INTO sys_menu (menu_id, menu_name, parent_id, order_num, menu_type, visible, status, perms, remark, create_by)
VALUES
  -- 空间按钮
  (90100, '空间查询', 9000, 1, 'F', 1, 0, 'wiki:space:list',   '', 'admin'),
  (90101, '空间新增', 9000, 2, 'F', 1, 0, 'wiki:space:add',    '', 'admin'),
  (90102, '空间修改', 9000, 3, 'F', 1, 0, 'wiki:space:edit',   '', 'admin'),
  (90103, '空间删除', 9000, 4, 'F', 1, 0, 'wiki:space:remove', '', 'admin'),
  -- 页面按钮
  (90110, '页面查询', 9000, 5, 'F', 1, 0, 'wiki:page:list',    '', 'admin'),
  (90111, '页面新增', 9000, 6, 'F', 1, 0, 'wiki:page:add',     '', 'admin'),
  (90112, '页面修改', 9000, 7, 'F', 1, 0, 'wiki:page:edit',    '', 'admin'),
  (90113, '页面删除', 9000, 8, 'F', 1, 0, 'wiki:page:remove',  '', 'admin'),
  -- 附件按钮
  (90120, '附件上传', 9000, 9,  'F', 1, 0, 'wiki:attach:edit',   '', 'admin'),
  (90121, '附件删除', 9000, 10, 'F', 1, 0, 'wiki:attach:remove', '', 'admin');

-- 授权：仅超级管理员（role_id=1）拥有 Wiki 全部菜单与按钮；
-- 部门主管/普通员工由管理员在【系统管理→角色管理】中按需分配。
INSERT IGNORE INTO sys_role_menu (role_id, menu_id)
SELECT 1, menu_id FROM sys_menu WHERE menu_id BETWEEN 900 AND 999 OR menu_id BETWEEN 9000 AND 9999 OR menu_id BETWEEN 90100 AND 90199;

SET FOREIGN_KEY_CHECKS = 1;

-- ------------------------------------------------------------
-- 3. 回滚（手工执行，按需取消注释）
-- ------------------------------------------------------------
-- 回滚授权与菜单：
-- DELETE FROM sys_role_menu WHERE menu_id BETWEEN 900 AND 999 OR menu_id BETWEEN 9000 AND 9999 OR menu_id BETWEEN 90100 AND 90199;
-- DELETE FROM sys_menu WHERE menu_id BETWEEN 900 AND 999 OR menu_id BETWEEN 9000 AND 9999 OR menu_id BETWEEN 90100 AND 90199;
-- 回滚表（含数据）：
-- DROP TABLE IF EXISTS wiki_attachment, wiki_page_version, wiki_page, wiki_space_member, wiki_space;
