---
name: context:all-database
description: "数据库连接、SQL 迁移与查询约定 — the database group entrypoint/router"
keywords: database, 数据库, schema, SQL, migration, 迁移, MyBatis-Plus, 数据权限, Hikari, logic-delete
related: []
date: 09-12-26
---

# Database Context

本文件是 agent-platform 的数据库上下文入口。当任务涉及表结构、迁移、SQL、ORM 映射或行级数据范围过滤时，请在 `process/context/all-context.md` 之后读取本文件。

---

## Scope

本组覆盖：

- 数据源与 ORM 配置：`spring.datasource`、Hikari 连接池、MyBatis-Plus 全局配置、分页插件与自动填充约定。
- 迁移脚本：`sql/` 下 10 个脚本（含新增 `sql/project-management.sql` 与 `sql/wiki-docs.sql`），含破坏性初始化脚本、权限初始化脚本与增量修复脚本；执行方式是手工 `mysql -u root -p < sql/xxx.sql`，没有 Flyway/Liquibase，也没有 `server/src/main/resources/db/migration/` 目录。`sql/wiki-docs.sql` 存在执行顺序约束：必须在 `sql/init-permissions.sql` 之后执行。
- 表族与实体映射：全库 43 张表（原有 34 张 + `pm_*` 5 张 + `wiki_*` 4 张），分为 `sys_*` 14、`llm_*` 4、`wf_*` 3、`agent_*` 3、`work_*` 3、`kb_*` 3、`skill_*` 4、`pm_*` 5、`wiki_*` 4；34 个 `@TableName` 实体（另有 `wiki_*` 4 个新增实体），关联表 `sys_user_role`、`sys_role_dept` 等没有实体，直接用 Mapper SQL 维护。`pm_*` 独立于 `work_*`，不复用、不迁移既有工作管理数据。`wiki_*` 与 `kb_*` 完全隔离：不修改 `sql/schema.sql` 与 `sql/knowledge.sql`，不读写 `kb_base` / `kb_document` / `kb_chunk`，不共享解析、分片、Embedding 与检索链路。
- 逻辑删除、审计列、复杂 SQL 写法与数据权限 SQL 约定。
- 已知边界：`llm_model.api_key` 明文入库、邮件口令存 `sys_config`、向量以 JSON float 数组存 `kb_chunk.embedding`、没有容器化数据库。

本组不覆盖：

- feature 专属迁移计划：属于 `process/features/`。
- CI/CD 与测试库环境：测试相关内容属于 tests 组。
- 鉴权逻辑与令牌规则：属于 auth 组。

## Read When

在以下任务中读取本入口：

- 修改 `server/src/main/resources/application.yml` 的数据源、Hikari 或 MyBatis-Plus 配置。
- 新增、调整或审查 `sql/*.sql`，尤其是建表、权限初始化、审计列补齐等破坏性或幂等脚本。
- 编写或调试 Mapper SQL、逻辑删除、审计字段自动填充、分页插件与数据范围过滤。
- 排查 34 张表与 29 个实体之间的映射差异，或需要确认某张表是否由实体维护。
- 评估密钥明文存储、JSON 向量存储、无容器化数据库等边界对改造方案的影响。
- 编写或审查 `sql/wiki-docs.sql` 与 `wiki_*` 四表（空间 / 页面 / 附件 / AST 块）的表结构、索引与逻辑删除约定，或确认 wiki 与 `kb_*` 的隔离边界。
- 处理 `sql/wiki-docs.sql` 与 `sql/init-permissions.sql` 的执行顺序（后者会删除 `menu_id >= 1000` 的菜单与 `sys_role_menu` 授权）。

## Quick Routing

本组暂无更深文档，入口即全部内容；需要细节时直接读下列源码路径：

- 配置与 ORM：`server/src/main/resources/application.yml:14-24`、`:63-76`，`server/pom.xml`，`server/src/main/java/com/aip/platform/config/MybatisPlusConfig.java:23-68`。
- 迁移与初始化：`sql/schema.sql:1-6`（兼容性与建库声明）、`sql/schema.sql`（761 行破坏性初始化）、`sql/init-permissions.sql`（110 行）、`sql/fix-menu-20260930.sql`（55 行）、`sql/fix-audit-columns-20261007.sql`（79 行）、`sql/knowledge.sql`（105 行）、`sql/skill-module.sql`（115 行）、`sql/skill-file.sql`（31 行）、`sql/skill-script.sql`（122 行）、`sql/project-management.sql`（`pm_*` 五表 + 800/8000 段菜单权限）、`sql/wiki-docs.sql`（187 行，`wiki_*` 四表 + 900/9000 段菜单权限，执行顺序约束与回滚步骤在头部注释）、`README.md:62-67`。
- 实体与 SQL 约定：`server/src/main/java/com/aip/platform/common/BaseEntity.java`、`server/src/main/java/com/aip/platform/system/entity/User.java:49-50`、`server/src/main/java/com/aip/platform/system/mapper/UserMapper.java:20-55`。
- 数据权限：`server/src/main/java/com/aip/platform/common/Constants.java:34-40`、`server/src/main/java/com/aip/platform/system/service/impl/SysUserServiceImpl.java:279-326`、`server/src/main/java/com/aip/platform/work/mapper/WorkLogMapper.java:22`、`server/src/main/java/com/aip/platform/work/mapper/WorkLogMapper.java:29`、`server/src/main/java/com/aip/platform/work/mapper/WorkLogMapper.java:47`、`server/src/main/java/com/aip/platform/work/service/impl/SummaryServiceImpl.java:223-240`。
- 项目管理表与实体：`sql/project-management.sql`、`server/src/main/java/com/aip/platform/pm/entity/`（`PmProject`、`PmProjectMember`、`PmIssue`、`PmSprint`、`PmIssueLink`）；五表显式审计字段与 `del_flag`，不继承 `BaseEntity`；`pm_project.issue_seq` 原子递增生成项目内议题编号。
- 知识文档表与实体：`sql/wiki-docs.sql`、`server/src/main/java/com/aip/platform/wiki/entity/`（`WikiSpace`、`WikiPage`、`WikiAttachment`、`WikiAstBlock`）与 `server/src/main/java/com/aip/platform/wiki/mapper/`；四表显式审计字段与 `del_flag`，不继承 `BaseEntity`；`wiki_ast_block.block_key` 为唯一索引，`block_key` 与 `structural_id` 用 `VARCHAR(700)` 以满足 InnoDB 索引键长上限。
- 存储边界：`docs/code-rag/step3-vector-store.md:11-12`、`:64-70`（pgvector 仅为文本提议，尚未实现）。

## Source Paths

- `server/src/main/resources/application.yml:14-24`：MySQL JDBC URL、默认 `root/root`、驱动 `com.mysql.cj.jdbc.Driver`、Hikari 5-30 连接池。
- `server/src/main/resources/application.yml:63-76`：`mapper-locations: classpath*:mapper/**/*.xml`、下划线转驼峰、`id-type: auto`、逻辑删除值 2 / 未删除值 0。
- `server/pom.xml`：Spring Boot 3.2.5、MyBatis-Plus 3.5.7（`mybatis-plus-spring-boot3-starter`）、`mysql-connector-j` 为 runtime。
- `sql/schema.sql:1-6`：声明 MySQL 5.7+ / MariaDB 10.6+，已在 MariaDB 11.8 验证，不使用 MySQL 8 专有语法；`:7-761` 含 `CREATE DATABASE ai_platform utf8mb4_general_ci`、`DROP TABLE IF EXISTS`、`CREATE TABLE` 与演示数据，属于破坏性初始化。
- `sql/init-permissions.sql`：110 行，58 个按钮权限与角色授权。
- `sql/fix-menu-20260930.sql`：55 行菜单修复。
- `sql/fix-audit-columns-20261007.sql`：79 行，通过 `information_schema.COLUMNS` 判存、`SET @sql IF` 与 `PREPARE/EXECUTE` 幂等补 `wf_instance`、`skill_script_log` 审计列。
- `sql/knowledge.sql`、`sql/skill-module.sql`、`sql/skill-file.sql`、`sql/skill-script.sql`：知识库与技能模块增量脚本，其中 `knowledge.sql` 注释说明 MySQL 无原生向量类型。
- `sql/wiki-docs.sql`：187 行，`USE ai_platform` 后用 `CREATE TABLE IF NOT EXISTS` 建 `wiki_space` / `wiki_page` / `wiki_attachment` / `wiki_ast_block` 四表（全部 `ENGINE=InnoDB DEFAULT CHARSET=utf8mb4`），随后写 900 段目录与 901–903 菜单、9000–9009 按钮权限与 `role_id = 1` 角色授权，末尾三条 `SELECT` 做执行后核对。
  - 表结构要点：`wiki_space`（`space_code` / `space_name` / `space_type` PROJECT|CODE / `description` / `status`）；`wiki_page`（`space_id` / `parent_id` 根页面为 0 / `title` / `doc_type` PRD|PLAN|MEETING|CODE / `source_type` MANUAL|AST / `content` MEDIUMTEXT 存 Markdown 原文 / `content_hash` / `sort_order` / `repo_id` / `rel_path`）；`wiki_attachment`（`page_id` / `space_id` / `file_name` / `stored_path` / `content_type` / `file_size` / `file_hash`，不内联二进制）；`wiki_ast_block`（`block_key` `<repo_id>:<rel_path>#<symbol>@<start_line>-<end_line>` / `page_id` / `repo_id` / `rel_path` / `lang` / `module` / `symbol` / `symbol_kind` / `class_signature` / `structural_id` / `start_line` / `end_line` / `content` / `content_hash` / `commit_id` / `status` ACTIVE|STALE）。
  - 索引：`wiki_space` 有 `idx_space_code (space_code)` 与 `idx_space_status (status, del_flag)`；`wiki_page` 有 `idx_page_space (space_id, parent_id, del_flag)`、`idx_page_type (doc_type, source_type)`、`idx_page_repo_path (repo_id, rel_path)`；`wiki_attachment` 有 `idx_att_page (page_id, del_flag)`、`idx_att_name (page_id, file_name)`；`wiki_ast_block` 有唯一索引 `uk_block_key (block_key)`、`idx_block_repo_path (repo_id, rel_path)`、`idx_block_page (page_id, status)`。
  - 逻辑删除约定：四表都带 `del_flag TINYINT NOT NULL DEFAULT 0`（0 存在 / 2 删除），实体侧统一 `@TableLogic(value = "0", delval = "2")`，与 `pm` / `skill` / `system` 一致；审计列 `create_by` / `create_time` / `update_by` / `update_time` 显式声明，仍由现有 `MetaObjectHandler` 按字段名填充。`wiki_space.space_code` 不建唯一索引，唯一性由服务层在有效空间内保证，逻辑删除后允许复用。
  - 与 `kb_*` 完全隔离：脚本不修改 `sql/schema.sql` 与 `sql/knowledge.sql`，不读写 `kb_base` / `kb_document` / `kb_chunk`，回滚也不触碰 `kb_*` 与其他模块数据。
  - 执行顺序约束（脚本头部注释「必读」）：必须在 `sql/init-permissions.sql` 之后执行 —— 后者会 `DELETE FROM sys_role_menu WHERE menu_id >= 1000` 与 `DELETE FROM sys_menu WHERE menu_id >= 1000`，会清掉本脚本写入的 9000 段按钮权限与对应角色授权（900 段目录与菜单不受影响）。一旦 `init-permissions.sql` 被重跑，必须补跑本脚本恢复 9000 段权限与授权；本脚本可重复执行（建表 `IF NOT EXISTS`、菜单先精确区间清理再插入、角色授权 `INSERT ... SELECT ... WHERE NOT EXISTS`）。
  - 清理区间约束：只允许 `DELETE FROM sys_menu WHERE menu_id IN (900, 901, 902, 903)` 与 `DELETE FROM sys_menu WHERE menu_id BETWEEN 9000 AND 9009`，**不得**使用 `BETWEEN 900 AND 9099`（会连带删除现有 1000–1063 系统管理按钮权限）。回滚步骤（删授权 → 删菜单 → `DROP TABLE` 四表 → `rm -rf ./data/wiki/`）同样写在头部注释。
- `README.md:62-67`：手工执行 `mysql -u root -p < sql/xxx.sql` 的入口说明。
- `server/src/main/java/com/aip/platform/common/BaseEntity.java`：`createBy`、`createTime`、`updateBy`、`updateTime`、`remark`，扩展参数用 `@TableField(exist = false)`。
- `server/src/main/java/com/aip/platform/system/entity/User.java:49-50`：`@TableLogic(value = "0", delval = "2")`。
- `server/src/main/java/com/aip/platform/config/MybatisPlusConfig.java:23-68`：`DbType.MYSQL` 分页插件、`BlockAttackInnerInterceptor`、`MetaObjectHandler` 从 `SecurityUtils.getUsername()` 自动填充，字段不存在时静默跳过。
- `server/src/main/java/com/aip/platform/system/mapper/UserMapper.java:20-55`：`USER_COLUMNS` / `USER_CONDITIONS`，含 `u.dept_id = #{q.scopeDeptId}`、`d.ancestors LIKE concat('%',#{q.scopeDeptId},'%')` 与 `deptIds` 的 `foreach`；仓库无 mapper XML，复杂 SQL 全走注解，如该文件的 `@Select("<script>")`。
- `server/src/main/java/com/aip/platform/common/Constants.java:34-40`：五种数据范围 `1 ALL`、`2 CUSTOM`、`3 DEPT`、`4 DEPT_AND_CHILD`、`5 SELF`。
- `server/src/main/java/com/aip/platform/system/service/impl/SysUserServiceImpl.java:279-326`：`buildDataScope()` 回填 `scopeDeptId`、`userId` 与自定义部门集合。
- `server/src/main/java/com/aip/platform/work/mapper/WorkLogMapper.java:22`、`:29`、`:47` 与 `server/src/main/java/com/aip/platform/work/service/impl/SummaryServiceImpl.java:223-240`：`dept_id` 与祖级路径过滤。
- `docs/code-rag/step3-vector-store.md:11-12`、`:64-70`：现有 `kb_chunk.embedding` 为 JSON 文本；pgvector compose、端口 55432 仅是文本提议，未实现。

## Update Triggers

在以下变化发生时更新本组：

- 数据源、连接池、MyBatis-Plus 全局配置、分页插件或自动填充规则变化。
- `sql/` 下脚本新增、改名、行数或行为变化，或表总数、表族归属、初始化方式变化。
- 实体新增/删除、`@TableName` 或 `@TableLogic` 约定变化，或出现 mapper XML。
- 数据范围常量、`buildDataScope()`、`USER_CONDITIONS`、工作日志过滤条件变化。
- `sql/wiki-docs.sql` 的表结构、索引、菜单/权限区间或执行顺序约束变化，或 `wiki_*` 与 `kb_*` 的隔离边界被打破。
- 密钥存储、向量存储或容器化数据库方案从当前边界变为实现。
- 本组内容增长到需要拆分为更深文档时。
