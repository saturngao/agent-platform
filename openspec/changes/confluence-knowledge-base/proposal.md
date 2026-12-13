# Proposal

## Why

平台现有 `knowledge-base` 能力面向 RAG 检索：文档上传后被解析、分片并生成 Embedding，正文被切碎后不再保留可读结构，无法承载“PRD / 方案 / 会议纪要”这类需要按目录沉淀、逐篇阅读和持续修订的项目文档，也没有代码文档的落点。`process/features/wiki-docs/_GUIDE.md:5-7` 已明确要求建设一个类 Confluence 的项目文档与代码文档中心，并**与现有 `kb_*` 知识库分开存储、使用独立库表与文件目录**，RAG 检索作为后续单独输入。`docs/code-rag/step1-ast-chunking.md` 已给出代码结构化元数据（块 ID、符号、行区间、排除目录）的可复用思路，但那是独立系统的任务书，不构成运行时能力。

## What Changes

- 新增 `wiki-docs` 能力：空间、页面树、人工文档（PRD / 方案 / 会议纪要）编辑、附件管理、AST 生成代码文档。
- 新增独立数据模型：`wiki_space`、`wiki_page`、`wiki_attachment`、`wiki_ast_block`；不复用 `kb_base` / `kb_document` / `kb_chunk`，不修改其表、接口、解析链路与前端页面，也不迁移既有数据。
- 结构化入库：页面正文以 Markdown 文本入库并保留标题、文档类型、来源类型、层级与排序等结构字段；代码文档除页面外，另以结构化块记录符号、类型、行区间与内容摘要；大文件一律以附件形式落盘，不内联进页面正文。
- 新增双来源：人工输入（`MANUAL`）与 AST 生成（`AST`）；AST 生成走结构化清单导入，服务端负责校验、块标识归一、幂等写入与失效标记，不在本变更内引入解析器运行时。
- 后端新增 `com.aip.platform.wiki` 业务域，沿用现有 `I*Service` / `ServiceImpl` / Mapper 注解 SQL / `R<T>` / `PageQuery` / `PageResult` / `@PreAuthorize` 模式；API 前缀 `/api/wiki/**`，权限码 `wiki:*`。
- 前端新增 `web/src/api/wiki.js` 与 `web/src/views/wiki/**` 页面；页面通过 `sys_menu` 动态路由下发，不新增前端静态路由。
- 新增幂等 SQL 脚本 `sql/wiki-docs.sql`：创建 `wiki_*` 表、写入菜单与按钮权限、初始化角色授权；不修改 `sql/schema.sql` 与 `sql/knowledge.sql`。
- 新增配置段 `platform.wiki.*`（文件根目录、附件大小上限、允许扩展名），不扩展 `platform.knowledge.*`。
- 所有实现任务按 TDD 执行：先补 JUnit 5 / Mockito 与 Vitest 测试，再实现生产代码；单元测试不启动 Spring 上下文、不连数据库、不访问模型端点或网络。
- 不在本次范围：RAG 接入（向量、Embedding、混合检索）、全文检索引擎、页面版本历史与评论、页面模板、跨空间移动、权限细粒度到页面级、导出 PDF/Word、解析器运行时（tree-sitter / JavaParser）、Docker 与 CI。

## Capabilities

### New Capabilities

- `wiki-docs`: 空间与页面树、人工项目文档与代码文档的双来源入库、附件文件化管理、AST 结构化块导入及其与 `kb_*` 知识库隔离的可验证系统行为。

### Modified Capabilities

无。

## Impact

- 后端新增业务域包 `server/src/main/java/com/aip/platform/wiki/`，以及对应 JUnit 5 测试目录。
- 前端新增 `web/src/api/wiki.js`、`web/src/views/wiki/**/*.vue` 与对应 Vitest 测试；不改动 `web/src/router/index.js`。
- 数据库新增 `wiki_*` 四张表与 `sql/wiki-docs.sql` 手工迁移脚本；仓库无 Flyway/Liquibase，需按现有约定手工执行。
- 菜单与权限新增 `wiki:*` 权限码，沿用 `sys_menu` 的 `M/C/F` 行驱动动态路由与按钮权限；菜单/按钮 ID 使用未占用的 `900` / `9000` 段。
- API 前缀新增 `/api/wiki/**`；鉴权沿用 Spring Security 登录态与方法级 `@PreAuthorize`，不修改登录/JWT 契约与 `identity-access-control` 基线。
- 新增本地文件根目录 `./data/wiki/`；上传仍走现有 `spring.servlet.multipart` 限制，不改动 `platform.upload.path` 与 `/uploads/**` 静态映射。
- 不改动 `knowledge-base` 能力、`kb_*` 表、`knowledge` 业务域、`workflow` 知识注入节点与智能体检索链路；`docs/code-rag/**` 仅作结构化元数据与排除规则参考，不作为运行时依赖。
