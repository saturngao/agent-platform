-- =============================================================
--  知识文档（wiki）模块：四张表 + 菜单 + 按钮权限 + 角色授权
--
--  与现有 kb_* 知识库完全隔离：不修改 sql/schema.sql 与 sql/knowledge.sql，
--  不读写 kb_base / kb_document / kb_chunk。
--
--  执行方式：mysql -h127.0.0.1 -uroot -p ai_platform < sql/wiki-docs.sql
--  可重复执行：全部使用 CREATE TABLE IF NOT EXISTS，菜单先精确区间清理再插入，
--  角色授权使用 INSERT ... SELECT ... WHERE NOT EXISTS。
--
--  【执行顺序约束 —— 必读】
--    1) 本脚本必须在 sql/init-permissions.sql 之后执行。
--       init-permissions.sql 会执行
--         DELETE FROM sys_role_menu WHERE menu_id >= 1000;
--         DELETE FROM sys_menu      WHERE menu_id >= 1000;
--       这会清掉本脚本写入的 9000 段按钮权限与对应角色授权
--       （900 段目录与菜单不受影响）。
--    2) 一旦 sql/init-permissions.sql 被重跑，必须补跑本脚本以恢复
--       9000 段按钮权限与授权；本脚本本身可重复执行，补跑成本可控。
--    3) 部署核对清单需确认 wiki:* 权限码存在于 sys_menu。
--
--  【回滚步骤】
--    -- 1. 删除角色授权（仅 900 / 9000 段，不触碰其他区间）
--    DELETE FROM sys_role_menu WHERE menu_id IN (900, 901, 902, 903);
--    DELETE FROM sys_role_menu WHERE menu_id BETWEEN 9000 AND 9009;
--    -- 2. 删除菜单（仅 900 / 9000 段；严禁使用 BETWEEN 900 AND 9099，
--    --    该区间会连带删除现有的 1000–1063 系统管理按钮权限）
--    DELETE FROM sys_menu WHERE menu_id IN (900, 901, 902, 903);
--    DELETE FROM sys_menu WHERE menu_id BETWEEN 9000 AND 9009;
--    -- 3. 删除本模块四张表
--    DROP TABLE IF EXISTS wiki_ast_block, wiki_attachment, wiki_page, wiki_space;
--    -- 4. 清理附件目录
--    rm -rf ./data/wiki/
--    回滚不触碰 kb_* 表与其他模块数据。
--
--  【清理区间约束 —— 必读】
--    菜单清理只允许使用
--      DELETE FROM sys_menu WHERE menu_id IN (900, 901, 902, 903)
--      DELETE FROM sys_menu WHERE menu_id BETWEEN 9000 AND 9009
--    绝对不要使用 BETWEEN 900 AND 9099，那会删除现有的 1000–1063 系统管理按钮权限。
-- =============================================================
USE ai_platform;

-- ---------------------------- 空间表 ----------------------------
CREATE TABLE IF NOT EXISTS wiki_space (
  space_id     BIGINT       NOT NULL AUTO_INCREMENT COMMENT '空间ID',
  space_code   VARCHAR(64)  NOT NULL                COMMENT '空间标识（服务层保证有效空间内唯一；不建唯一索引，逻辑删除后允许复用）',
  space_name   VARCHAR(128) NOT NULL                COMMENT '空间名称',
  space_type   VARCHAR(32)  NOT NULL DEFAULT 'PROJECT' COMMENT '空间类型 PROJECT/CODE',
  description  VARCHAR(500) DEFAULT NULL            COMMENT '空间说明',
  status       TINYINT      NOT NULL DEFAULT 0      COMMENT '状态 0正常 1停用',
  create_by    VARCHAR(64)  DEFAULT NULL            COMMENT '创建者',
  create_time  DATETIME     DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  update_by    VARCHAR(64)  DEFAULT NULL            COMMENT '更新者',
  update_time  DATETIME     DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  del_flag     TINYINT      NOT NULL DEFAULT 0      COMMENT '删除标记 0存在 2删除',
  PRIMARY KEY (space_id),
  KEY idx_space_code (space_code),
  KEY idx_space_status (status, del_flag)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='知识文档-空间表';

-- ---------------------------- 页面表 ----------------------------
CREATE TABLE IF NOT EXISTS wiki_page (
  page_id      BIGINT       NOT NULL AUTO_INCREMENT COMMENT '页面ID',
  space_id     BIGINT       NOT NULL                COMMENT '所属空间ID',
  parent_id    BIGINT       NOT NULL DEFAULT 0      COMMENT '父页面ID，根页面为 0',
  title        VARCHAR(255) NOT NULL                COMMENT '页面标题',
  doc_type     VARCHAR(32)  NOT NULL                COMMENT '文档类型 PRD/PLAN/MEETING/CODE',
  source_type  VARCHAR(16)  NOT NULL DEFAULT 'MANUAL' COMMENT '来源类型 MANUAL/AST',
  content      MEDIUMTEXT   DEFAULT NULL            COMMENT 'Markdown 正文（不存二进制）',
  content_hash VARCHAR(64)  DEFAULT NULL            COMMENT '正文内容哈希',
  sort_order   INT          NOT NULL DEFAULT 0      COMMENT '同级排序值',
  repo_id      VARCHAR(64)  DEFAULT NULL            COMMENT '仓库标识（AST 来源）',
  rel_path     VARCHAR(500) DEFAULT NULL            COMMENT '仓库内 POSIX 相对路径（AST 来源）',
  create_by    VARCHAR(64)  DEFAULT NULL            COMMENT '创建者',
  create_time  DATETIME     DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  update_by    VARCHAR(64)  DEFAULT NULL            COMMENT '更新者',
  update_time  DATETIME     DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  del_flag     TINYINT      NOT NULL DEFAULT 0      COMMENT '删除标记 0存在 2删除',
  PRIMARY KEY (page_id),
  KEY idx_page_space (space_id, parent_id, del_flag),
  KEY idx_page_type (doc_type, source_type),
  KEY idx_page_repo_path (repo_id, rel_path)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='知识文档-页面表';

-- ---------------------------- 附件表 ----------------------------
CREATE TABLE IF NOT EXISTS wiki_attachment (
  attachment_id BIGINT       NOT NULL AUTO_INCREMENT COMMENT '附件ID',
  page_id       BIGINT       NOT NULL                COMMENT '所属页面ID',
  space_id      BIGINT       NOT NULL                COMMENT '所属空间ID',
  file_name     VARCHAR(255) NOT NULL                COMMENT '原始文件名',
  stored_path   VARCHAR(500) NOT NULL                COMMENT '磁盘存储路径',
  content_type  VARCHAR(128) DEFAULT NULL            COMMENT '内容类型',
  file_size     BIGINT       NOT NULL DEFAULT 0      COMMENT '文件字节数',
  file_hash     VARCHAR(64)  DEFAULT NULL            COMMENT '文件内容哈希',
  create_by     VARCHAR(64)  DEFAULT NULL            COMMENT '创建者',
  create_time   DATETIME     DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  update_by     VARCHAR(64)  DEFAULT NULL            COMMENT '更新者',
  update_time   DATETIME     DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  del_flag      TINYINT      NOT NULL DEFAULT 0      COMMENT '删除标记 0存在 2删除',
  PRIMARY KEY (attachment_id),
  KEY idx_att_page (page_id, del_flag),
  KEY idx_att_name (page_id, file_name)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='知识文档-附件表';

-- -------------------------- AST 代码块表 ------------------------
-- block_key 采用 VARCHAR(700) 以满足 InnoDB 索引键长上限；
-- 服务端需保证生成的 block_key 不超过 700 字符。
CREATE TABLE IF NOT EXISTS wiki_ast_block (
  block_id         BIGINT       NOT NULL AUTO_INCREMENT COMMENT '代码块ID',
  block_key        VARCHAR(700) NOT NULL                COMMENT '块标识 <repo_id>:<rel_path>#<symbol>@<start_line>-<end_line>',
  page_id          BIGINT       NOT NULL                COMMENT '所属页面ID',
  repo_id          VARCHAR(64)  NOT NULL                COMMENT '仓库标识',
  rel_path         VARCHAR(500) NOT NULL                COMMENT '仓库内 POSIX 相对路径',
  lang             VARCHAR(32)  DEFAULT NULL            COMMENT '语言',
  module           VARCHAR(64)  DEFAULT NULL            COMMENT '模块',
  symbol           VARCHAR(255) DEFAULT NULL            COMMENT '符号名',
  symbol_kind      VARCHAR(32)  DEFAULT NULL            COMMENT '符号类型',
  class_signature  VARCHAR(500) DEFAULT NULL            COMMENT '类签名',
  structural_id    VARCHAR(700) DEFAULT NULL            COMMENT '结构标识',
  start_line       INT          NOT NULL                COMMENT '起始行号',
  end_line         INT          NOT NULL                COMMENT '结束行号',
  content          MEDIUMTEXT   DEFAULT NULL            COMMENT '代码内容',
  content_hash     VARCHAR(64)  DEFAULT NULL            COMMENT '内容哈希',
  commit_id        VARCHAR(64)  DEFAULT NULL            COMMENT '提交标识',
  status           VARCHAR(16)  NOT NULL DEFAULT 'ACTIVE' COMMENT '状态 ACTIVE/STALE',
  create_by        VARCHAR(64)  DEFAULT NULL            COMMENT '创建者',
  create_time      DATETIME     DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  update_by        VARCHAR(64)  DEFAULT NULL            COMMENT '更新者',
  update_time      DATETIME     DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  del_flag         TINYINT      NOT NULL DEFAULT 0      COMMENT '删除标记 0存在 2删除',
  PRIMARY KEY (block_id),
  UNIQUE KEY uk_block_key (block_key),
  KEY idx_block_repo_path (repo_id, rel_path),
  KEY idx_block_page (page_id, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='知识文档-AST代码块表';

-- ---------------------------- 菜单 ----------------------------
-- 清理区间必须精确：只删 900–903 与 9000–9009，
-- 严禁 BETWEEN 900 AND 9099（会删除现有 1000–1063 系统管理按钮权限）。
DELETE FROM sys_role_menu WHERE menu_id IN (900, 901, 902, 903);
DELETE FROM sys_role_menu WHERE menu_id BETWEEN 9000 AND 9009;
DELETE FROM sys_menu WHERE menu_id IN (900, 901, 902, 903);
DELETE FROM sys_menu WHERE menu_id BETWEEN 9000 AND 9009;

-- 目录 + 菜单
INSERT INTO sys_menu
  (menu_id, menu_name, parent_id, order_num, path, component, menu_type, visible, status, perms, icon, remark, create_by)
VALUES
  (900, '知识文档',   0,   9, '/wiki', NULL,                'M', 0, 0, '',                 'Reading',      '知识文档目录', 'admin'),
  (901, '空间管理',   900, 1, 'space',  'wiki/space/index', 'C', 0, 0, 'wiki:space:list', 'FolderOpened', '文档空间管理', 'admin'),
  (902, '文档中心',   900, 2, 'doc',    'wiki/doc/index',   'C', 0, 0, 'wiki:doc:list',   'Document',     '项目文档中心', 'admin'),
  (903, '代码文档',   900, 3, 'code',   'wiki/code/index',  'C', 0, 0, 'wiki:doc:list',   'Cpu',          'AST 生成代码文档', 'admin');

-- 按钮级权限
INSERT INTO sys_menu
  (menu_id, menu_name, parent_id, order_num, menu_type, visible, status, perms, remark, create_by)
VALUES
  (9000, '空间新增',   901, 1, 'F', 1, 0, 'wiki:space:add',        '空间新增', 'admin'),
  (9001, '空间修改',   901, 2, 'F', 1, 0, 'wiki:space:edit',       '空间修改', 'admin'),
  (9002, '空间删除',   901, 3, 'F', 1, 0, 'wiki:space:remove',     '空间删除', 'admin'),
  (9003, '文档新增',   902, 1, 'F', 1, 0, 'wiki:doc:add',          '文档新增', 'admin'),
  (9004, '文档修改',   902, 2, 'F', 1, 0, 'wiki:doc:edit',         '文档修改', 'admin'),
  (9005, '文档删除',   902, 3, 'F', 1, 0, 'wiki:doc:remove',       '文档删除', 'admin'),
  (9006, '附件上传',   902, 4, 'F', 1, 0, 'wiki:attachment:upload','附件上传', 'admin'),
  (9007, '附件删除',   902, 5, 'F', 1, 0, 'wiki:attachment:remove','附件删除', 'admin'),
  (9008, '代码文档生成', 903, 1, 'F', 1, 0, 'wiki:ast:generate',   'AST 清单导入', 'admin');

-- 角色授权：管理员角色（role_id = 1），重复执行不产生重复授权
INSERT INTO sys_role_menu (role_id, menu_id)
SELECT 1, m.menu_id
FROM sys_menu m
WHERE (m.menu_id IN (900, 901, 902, 903) OR m.menu_id BETWEEN 9000 AND 9009)
  AND NOT EXISTS (
    SELECT 1 FROM sys_role_menu rm WHERE rm.role_id = 1 AND rm.menu_id = m.menu_id
  );

-- ---------------------------- 校验 ----------------------------
SELECT table_name FROM information_schema.tables
WHERE table_schema = DATABASE() AND table_name LIKE 'wiki\_%' ORDER BY table_name;

SELECT menu_id, menu_name, parent_id, path, component, menu_type, perms FROM sys_menu
WHERE menu_id IN (900, 901, 902, 903) OR menu_id BETWEEN 9000 AND 9009 ORDER BY menu_id;

SELECT role_id, COUNT(*) AS granted FROM sys_role_menu
WHERE (menu_id IN (900, 901, 902, 903) OR menu_id BETWEEN 9000 AND 9009)
GROUP BY role_id;
