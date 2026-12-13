# Tasks

## 1. 数据库、配置与权限基线

- [x] 1.1 新增 `sql/wiki-docs.sql`，用 `CREATE TABLE IF NOT EXISTS` 创建 `wiki_space`、`wiki_page`、`wiki_attachment`、`wiki_ast_block`，显式声明 `create_by` / `create_time` / `update_by` / `update_time` / `del_flag TINYINT NOT NULL DEFAULT 0`，并为 `wiki_ast_block` 的 `block_key` 建唯一索引、为 `(repo_id, rel_path)` 建索引；验证脚本在测试库连续执行两次无报错，且四张表与索引存在
- [x] 1.2 在同一脚本中写入目录菜单 900、菜单 901–903（`component` 分别为 `wiki/space/index`、`wiki/doc/index`、`wiki/code/index`）、按钮 9000–9009 与 `wiki:space:*` / `wiki:doc:*` / `wiki:attachment:*` / `wiki:ast:generate` 权限码，角色授权用 `INSERT ... SELECT ... WHERE NOT EXISTS`；验证重复执行后 `sys_menu` 无重复记录且 `sys_role_menu` 授权不重复
- [x] 1.3 在脚本头部注释中写明执行顺序约束（必须在 `sql/init-permissions.sql` 之后执行，因其会删除 `menu_id >= 1000` 的菜单与授权）与回滚步骤；验证注释包含删除 900 / 9000 段菜单及 `sys_role_menu` 关联、`DROP TABLE wiki_*` 的语句，且不触碰 `kb_*` 表
- [x] 1.4 在 `server/src/main/resources/application.yml` 新增 `platform.wiki.*`（`dir` 默认 `./data/wiki`、`attachment-max-size`、`allowed-extensions`）；验证 `platform.knowledge.*` 与 `spring.servlet.multipart.*` 未被修改（`git diff` 核对）
- [x] 1.5 将 `./data/wiki/` 纳入忽略规则；验证 `git status --porcelain` 不再出现该目录下的文件

## 2. 后端空间与页面树

- [x] 2.1 先写 `PageTreeValidatorTest`，覆盖同级同名拒绝、父页面跨空间拒绝、移动到自身拒绝、移动到后代拒绝、删除含子页面拒绝、删除含页面空间拒绝；运行 `cd server && mvn -Dtest=PageTreeValidatorTest test` 确认失败
- [x] 2.2 先写 `PageOrderApplierTest`，覆盖同级有序 ID 重排、跨父页面 ID 拒绝、排序不改变父子关系；运行 `mvn -Dtest=PageOrderApplierTest test` 确认失败
- [x] 2.3 新增 `com.aip.platform.wiki` 的 `entity` / `dto` / `mapper` / `service` / `service/impl` 空间与页面代码，实体显式声明审计字段并使用 `@TableLogic(value = "0", delval = "2")`，不继承 `BaseEntity`、不复用 `knowledge` 域；把 2.1 / 2.2 的规则实现为可直接 `new` 的纯逻辑组件，运行 2.1 / 2.2 测试直到全绿
- [x] 2.4 新增 `WikiSpaceController` 与 `WikiPageController`（`/api/wiki/space`、`/api/wiki/page`，返回 `R<T>` 与 `R<PageResult<T>>`，入参 `PageQuery`，写接口加 `@PreAuthorize("@permissionChecker.has('wiki:space:add')")` 等权限码），并写对应 `WikiSpaceControllerTest` / `WikiPageControllerTest`（JUnit 5 + Mockito，不启动 Spring 上下文）；验证 `mvn -Dtest=WikiSpaceControllerTest,WikiPageControllerTest test` 全绿
- [x] 2.5 实现页面结构化查询（按空间、文档类型、来源类型、标题关键字组合过滤 + 分页）并写 `WikiPageQueryTest`；验证组合过滤只返回同时满足全部条件的页面，且分页结果包含 rows、total、pageNum、pageSize、totalPages
- [x] 2.6 写 `DocTypeGuardTest` 覆盖 PRD / 方案 / 会议纪要合法类型、非法类型拒绝、来源类型为 AST 的页面拒绝人工正文更新；实现文档类型校验与 AST 页面只读守卫，运行该测试全绿

## 3. 后端附件

- [x] 3.1 先写 `AttachmentRuleValidatorTest`，覆盖超过大小上限拒绝、扩展名不在白名单拒绝、同页同名拒绝、删除时磁盘文件缺失静默完成；运行 `mvn -Dtest=AttachmentRuleValidatorTest test` 确认失败
- [x] 3.2 实现 `wiki_attachment` 的 entity / dto / mapper / service 与 `WikiAttachmentStore`（文件写入 `platform.wiki.dir` 下按 `space_id/page_id/` 分层，先校验后落盘，删除时删除磁盘文件且文件缺失不报错）；运行 3.1 测试直到全绿
- [x] 3.3 新增 `WikiAttachmentController`（上传、列表、下载、删除；下载返回原始文件名与原 `content_type`；写接口加 `wiki:attachment:upload` / `wiki:attachment:remove`）并写 `WikiAttachmentControllerTest`；验证上传校验失败时文件目录无残留、下载响应文件名与内容类型为原始值
- [x] 3.4 写 `PageAttachmentCascadeTest` 并实现页面删除连带附件逻辑删除；验证删除不含子页面但含附件的页面后，其全部附件不再出现在任何附件查询中

## 4. 后端 AST 清单导入

- [x] 4.1 先写 `AstBlockKeyTest`（块标识格式 `<repo_id>:<rel_path>#<symbol>@<start_line>-<end_line>`、symbol 为空用 `__file__`、同文件多符号标识互不相同）与 `AstManifestValidatorTest`（字段缺失整批拒绝、命中排除路径整批拒绝、`rel_path` 规范为无前导 `./` 的 POSIX 路径）；运行 `mvn -Dtest=AstBlockKeyTest,AstManifestValidatorTest test` 确认失败
- [x] 4.2 实现块标识生成与清单校验的纯逻辑组件（排除路径至少包含 `node_modules`、`dist`、`target`、`.git`、`data`、`code-rag`）；运行 4.1 测试直到全绿
- [x] 4.3 先写 `AstImportPlanTest`，覆盖按 `rel_path` 聚合生成或更新 AST 页面、重复导入同一清单只更新不新增、未出现的既有块标记为失效且不物理删除；实现 `WikiAstImportService`（单事务、幂等 upsert、失效标记）与 `wiki_ast_block` mapper，运行该测试全绿
- [x] 4.4 新增 `WikiAstImportController`（`/api/wiki/ast/import`，`@PreAuthorize("@permissionChecker.has('wiki:ast:generate')")`）并写 `WikiAstImportControllerTest`；验证字段缺失或命中排除路径时整批拒绝且不写入任何代码块

## 5. 前端页面与 API

- [x] 5.1 先写 `web/src/api/wiki.test.js`（`vi.mock('@/utils/request')`），覆盖空间、页面、附件、AST 导入的参数映射；运行 `cd web && npm test -- src/api/wiki.test.js` 确认失败后实现 `web/src/api/wiki.js`（沿用 `@/utils/request` 的 `http` 与 `/api` baseURL），重跑至全绿
- [x] 5.2 先写页面树与附件前端校验测试（`web/src/views/wiki/doc/pageTree.test.js`、`web/src/views/wiki/doc/attachmentRule.test.js`），再实现对应纯函数；运行 `npm test -- src/views/wiki` 全绿
- [x] 5.3 抽出 `web/src/utils/markdown.js`（复用已安装的 `markdown-it` 与 `highlight.js`）并写 `web/src/utils/markdown.test.js`；验证 `views/skill/list/index.vue`、`views/agent/chat/index.vue`、`views/work/summary/index.vue` 三处既有 `renderMd` 未被修改
- [x] 5.4 实现 `web/src/views/wiki/space/index.vue`、`web/src/views/wiki/doc/index.vue`、`web/src/views/wiki/code/index.vue`（Vue 3 `<script setup>` + Element Plus）；验证 `npm test` 与 `npm run build` 全绿
- [x] 5.5 核对 `sql/wiki-docs.sql` 中 901–903 的 `component` 字符串与 `web/src/views/wiki/**/index.vue` 一一对应；验证登录后 `/wiki/space`、`/wiki/doc`、`/wiki/code` 均能打开且不出现 404

## 6. 集成验证与收尾

- [x] 6.1 在 `server/` 执行 `mvn test`、在 `web/` 执行 `npm test`，验证两端全部测试通过且进程正常退出
- [x] 6.2 在无数据库、无模型端点、无 SMTP 条件下复跑 `cd server && mvn -o test` 与 `cd web && npm test`；扫描测试源码确认无 `@SpringBootTest`、`DataSource`、HTTP 客户端、`ProcessBuilder` 或真实网络调用
- [x] 6.3 手工冒烟（按 `design.md` 迁移步骤）：创建空间 → 创建根页面与子页面 → 创建 PRD / 方案 / 会议纪要 → 上传附件并下载 → 拒绝超限与非法扩展名 → 同级同名与移动环路被拒绝 → 导入 AST 清单 → 重复导入幂等 → 移除某块后标记失效 → 人工编辑 AST 页面被拒绝；验证 `kb_base` / `kb_document` / `kb_chunk` 数据与知识库检索结果未改变
- [x] 6.4 更新 `process/context/database/all-database.md`、`process/context/uxui/all-uxui.md` 与 `process/features/wiki-docs/_GUIDE.md`，记录 `wiki_*` 表、`/wiki` 页面与模块状态；运行上下文发现校验并确认 0 warnings / 0 failures
- [x] 6.5 运行 `openspec-cn validate confluence-knowledge-base`，验证变更制品结构通过校验

## Workflow follow-up

- 审查通过后归档该变更，并将 `wiki-docs` 能力合并进主 specs。
- 后续单独开变更接入 AST 解析器运行时（tree-sitter / JavaParser 或 `docs/code-rag` 管线）与 RAG 输入。
