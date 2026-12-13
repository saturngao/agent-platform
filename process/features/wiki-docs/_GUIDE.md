# wiki-docs

<!-- Part of agent-platform -->

## Scope

类 Confluence 的项目文档与代码文档中心，人工输入文档与基于 AST 自动生成的代码文档并存，结构化入库并支持大文件附件管理。该域与现有 `knowledge` 文档知识库分开存储，使用独立库表与文件目录；RAG 检索作为后续单独输入，本期不与 `kb_*` 打通。

## Key Source Files

- `openspec/changes/confluence-knowledge-base/`：当前变更的 proposal / spec / design / tasks。
- `sql/wiki-docs.sql`：`wiki_space`、`wiki_page`、`wiki_attachment`、`wiki_ast_block` 四表，900 段目录与 901–903 菜单、9000–9009 按钮权限、`wiki:*` 权限码与角色授权；手工幂等执行，执行顺序约束与回滚步骤在头部注释。
- `server/src/main/java/com/aip/platform/wiki/`：`entity`（`WikiSpace`、`WikiPage`、`WikiAttachment`、`WikiAstBlock`）/ `dto`（15 个）/ `mapper` / `service` / `service/impl` / `controller`（`WikiSpaceController`、`WikiPageController`、`WikiAttachmentController`、`WikiAstImportController`）/ `support`（`WikiConstants`、`PageTreeValidator`、`PageOrderApplier`、`DocTypeGuard`、`AttachmentRuleValidator`、`WikiAttachmentStore`、`AstBlockKey`、`AstManifestValidator`、`AstImportPlan`、`WikiPageQueryFilter`）；接口前缀 `/api/wiki/**`，写操作权限码 `wiki:space:*` / `wiki:doc:*` / `wiki:attachment:*` / `wiki:ast:generate`。
- `server/src/test/java/com/aip/platform/wiki/`：14 个 JUnit 5 + Mockito 测试（controller 4 个、service/impl 3 个、support 7 个）；不启动 Spring 上下文，不依赖数据库、模型端点或 SMTP。
- `server/src/main/resources/application.yml` 的 `platform.wiki.*`：`dir`（附件根目录，默认 `./data/wiki`，按 `space_id/page_id/` 分层）、`attachment-max-size`（`50MB`）、`allowed-extensions`（`pdf,doc,docx,xls,xlsx,ppt,pptx,md,txt,csv,png,jpg,jpeg,zip`）。
- `web/src/api/wiki.js`、`web/src/views/wiki/{space,doc,code}/index.vue`、`web/src/views/wiki/doc/pageTree.js`、`web/src/views/wiki/doc/attachmentRule.js`、`web/src/utils/markdown.js`：`/api/wiki/**` 请求封装、3 个动态路由页面、前端纯函数校验与共享 Markdown 渲染工具；Vitest 覆盖 API 参数映射、页面树、附件规则与 Markdown 渲染。

## Related Context

- `process/context/planning/all-planning.md`：文档中心规划资料。
- `process/context/database/all-database.md`：后续独立库表设计入口。
- `process/features/knowledge/_GUIDE.md`：边界声明，与文档知识库分开存储。
- `docs/code-rag/step1-ast-chunking.md`：AST 分块参考，但作为独立输入而非复用现有知识库。

## Current Status

Status: in-progress

理由：`confluence-knowledge-base` 变更正在 apply；`wiki_*` 四表与 900/9000 段菜单权限、后端空间/页面树/附件/AST 清单导入与前端三个页面、API、共享 Markdown 工具均已实现并有单元测试覆盖，等待手工冒烟、OpenSpec 变更校验和归档。AST 解析器运行时与 RAG 输入留待后续独立变更。

## Folder Contents

```
process/features/wiki-docs/
  active/       -- 进行中的计划（每个任务放在 `{slug}_{date}/` 任务目录中）
  completed/    -- 已归档的计划
  backlog/      -- 延后或待启动的计划
```

计划、规格、报告与参考材料统一放在每个 `{slug}_{date}/` 任务目录内；不要创建同级的 `reports/` 或 `references/` 目录。
