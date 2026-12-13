# Design

## Context

动机参见 `proposal.md` 的 Why，行为契约见 `specs/wiki-docs/spec.md`。现状约束（均已核对源码）：

- 现有知识库是检索导向的：`KnowledgeBase` / `KnowledgeDocument` / `KnowledgeChunk` 映射 `kb_base` / `kb_document` / `kb_chunk`，正文被 `TextSplitter` 切碎后不再保留可读结构；`knowledge` 域没有 `dto` / `vo` 子包，控制器直接用裸实体与 `Map` 收参（`server/src/main/java/com/aip/platform/knowledge/controller/KnowledgeBaseController.java:34-37`）。
- `BaseEntity` 含 `remark` 与 `params`（`common/BaseEntity.java:20-36`），而 `params` 带 `@TableField(exist = false)`；审计字段由 `MetaObjectHandler` 按字段名填充（`config/MybatisPlusConfig.java:36-68`），全仓库没有 `@TableField(fill = ...)`。逻辑删除全局配置为 `del_flag` 0/2（`application.yml:71-76`），各模块自行决定是否加 `@TableLogic`。
- 菜单与按钮权限完全由 `sys_menu` 行驱动，前端用 `import.meta.glob('/src/views/**/*.vue')` 把 `component` 字符串解析为真实文件（`web/src/stores/modules/permission.js:8-33`），写错会静默回落 404。已占用菜单 ID 段：1–5、100–106、1060–1063、200–202、300–301、400、500–502、600、6000–6006、700、7000–7004、800–805、8000–8040、1000–1063、2000–2011、3000–3013、4000–4005、5000–5023。`sql/init-permissions.sql:12-13` 会 `DELETE FROM sys_menu WHERE menu_id >= 1000` 并同步清理 `sys_role_menu`，因此 9000 段按钮权限会被该脚本清掉（现有 6000 / 7000 / 8000 段同理），执行顺序与重跑策略必须显式处理。
- 文件上传现状：`spring.servlet.multipart.max-file-size: 60MB`（`application.yml:34-38`），通用上传目录 `platform.upload.path: ./uploads`（`application.yml:102-103`），知识库落盘目录由 `platform.knowledge.dir` 注入（`knowledge/file/KnowledgeFileStore.java:27`）。
- 前端为 Vue 3 `<script setup>` + Element Plus，Markdown 渲染用 `markdown-it` + `highlight.js`，且在三个页面各自定义了一份 `renderMd`（`views/skill/list/index.vue:662`、`views/agent/chat/index.vue:103`、`views/work/summary/index.vue:260`）。
- 测试基线：后端 17 个测试文件全部是 JUnit 5 + Mockito，无 `@SpringBootTest`；前端 `vitest.config.js` 用 jsdom，现有 4 个测试覆盖工具/API/状态函数，尚无组件挂载测试。
- `docs/code-rag/step1-ast-chunking.md` 是独立系统的任务书：它定义的块 ID 契约、符号类型集合、排除目录与增量/失效思路可作参考，但它本身不构成运行时能力。

## Goals / Non-Goals

**Goals:**

- 建立与 `knowledge` 完全隔离的 `wiki` 后端业务域与 `wiki_*` 四张表，不共享解析、分片、Embedding 与检索链路。
- 让页面树约束（同级同名、移动环路、删除保护）与附件规则（大小、扩展名、同名、落盘）成为可直接单测的纯逻辑。
- 让 AST 清单导入的校验、块标识归一、幂等更新与失效标记成为纯逻辑，不依赖解析器运行时。
- 前端以动态菜单暴露空间、文档中心、代码文档三个页面，不新增静态路由。

**Non-Goals:**

- 不引入 tree-sitter、JavaParser 或任何 AST 解析运行时；解析器产出由后续独立变更接入。
- 不实现 RAG：不做 Embedding、向量、混合检索、全文检索引擎。
- 不实现页面版本历史、评论、模板、跨空间移动、页面级权限、导出。
- 不新增 Flyway/Liquibase、数据库测试框架、容器化与 CI。
- 不修改 `identity-access-control`、`platform-foundation`、`knowledge-base` 任何既有需求。

## Decisions

### 1. 独立 `wiki` 业务域与 `wiki_*` 四表，不复用 `kb_*`

采用 `com.aip.platform.wiki` 与 `wiki_space` / `wiki_page` / `wiki_attachment` / `wiki_ast_block`。`kb_document` 的语义是“待切片的原文”，`kb_chunk` 的语义是“检索片段”，两者都没有标题、层级、文档类型、来源类型与排序字段；复用意味着给检索链路加结构化字段，会改变 `knowledge-base` 的既有行为并污染分片与召回逻辑。附件与 AST 块在 `kb_*` 中也没有对应实体。

备选方案：给 `kb_document` 加 `doc_type` / `parent_id` 复用。放弃原因是会把“阅读型文档”与“检索型语料”混在一张表，既破坏既有检索契约，也无法表达附件与代码块。

### 2. 显式审计字段，不继承 `BaseEntity`

四张表显式声明 `create_by` / `create_time` / `update_by` / `update_time` / `del_flag TINYINT NOT NULL DEFAULT 0`，审计值仍由现有 `MetaObjectHandler` 按字段名填充。`BaseEntity` 的 `remark` / `params` 在本模型中不需要，而 `params` 带 `@TableField(exist = false)`，继承后若表无对应列容易出现映射歧义；`pm` 域已有不继承的先例。

`del_flag` 使用 `@TableLogic(value = "0", delval = "2")`，与 `pm` / `skill` / `system` 一致，使“有效记录”语义在查询层统一；`knowledge` 域手工 `eq(del_flag, 0)` 的写法不复制。

备选方案：继承 `BaseEntity` 并补 `remark` / `params` 列。放弃原因是为不需要的字段增加存储与接口负担。

### 3. 后端分层沿用现有轻量风格，但新增 `dto`

按 `entity` / `dto` / `mapper` / `service` / `service/impl` / `controller` 组织，Mapper 用 `@Select("<script>")` 注解 SQL，Service 接口 `I*Service` 不继承 `IService`，实现继承 `ServiceImpl`；返回 `R<T>`，列表返回 `R<PageResult<T>>`，入参用 `PageQuery`；校验失败抛 `BusinessException` 由 `GlobalExceptionHandler` 转 `R.fail`。

新增 `dto` 是因为页面创建/移动、附件上传、AST 清单导入的入参形状与持久化对象差异明显（清单是嵌套结构，移动是 ID 对），继续用 entity 收参会把校验逻辑压进持久化对象。`knowledge` 域无 DTO 是历史写法，不作为约束。

### 4. 页面树约束与排序做成纯逻辑组件

抽出可直接 `new` 的纯逻辑组件承载：同级同名判定、父页面同空间校验、移动环路检测（沿 `parent_id` 向上回溯祖先链）、删除保护判定、同级排序值写回。这些都不需要数据库连接即可用 JUnit 5 覆盖边界，符合“不启动 Spring 上下文、不连库”的测试约束。

排序用整型 `sort_order` 持久化，同级重排接口一次接收有序页面 ID，在事务内校验全部 ID 属于同一父页面后写回；顺序不改变层级与父子关系。

备选方案：依赖数据库递归 CTE 做环路检测。放弃原因是 MySQL 5.7 兼容性与单测不可达（需要真实库）。

### 5. 附件走独立文件根目录与独立表，正文不内联二进制

附件文件写入 `platform.wiki.dir`（默认 `./data/wiki/`），按 `space_id/page_id/` 分层存放，数据库只存 `file_name` / `stored_path` / `content_type` / `file_size` / `file_hash`。下载以 `Content-Disposition` 返回原始文件名与原 `content_type`。上传校验先于落盘：先校验大小上限与扩展名白名单，再写文件，校验失败保证目录中无残留。

删除附件时逻辑删除元数据并删除磁盘文件；文件已不存在时静默完成（幂等）。页面删除在同事务内逻辑删除其附件。

备选方案：复用 `platform.upload.path` 与 `/uploads/**` 静态映射。放弃原因是会把 wiki 附件暴露在既有静态资源路径下，绕过附件归属校验，也违反“独立文件目录”的隔离要求。

### 6. AST 生成走“结构化清单导入”，不引入解析器运行时

服务端提供清单导入入口，接收 `repo_id` + 块数组（`rel_path` / `lang` / `module` / `symbol` / `symbol_kind` / `class_signature` / `structural_id` / `start_line` / `end_line` / `content` / `content_hash` / `commit_id`），服务端负责：字段完整性校验、排除路径校验、块标识生成、按 `rel_path` 聚合生成/更新 `AST` 来源页面、幂等 upsert、未出现块标记失效。

块标识采用 `<repo_id>:<rel_path>#<symbol>@<start_line>-<end_line>`，`symbol` 为空时用 `__file__` 占位，与 `docs/code-rag/step1-ast-chunking.md:150-158` 的契约保持一致，以便后续解析器产出可直接对接；`rel_path` 统一 POSIX 相对路径且不含前导 `./`。失效标记用 `status`（`ACTIVE` / `STALE`）表达，不物理删除，保留后续增量与审计能力。

排除路径至少包含 `node_modules`、`dist`、`target`、`.git`、`data`、`code-rag`；命中即整批拒绝并报告命中路径，避免脏块进入库。

`AST` 来源页面禁止人工编辑正文（拒绝并说明原因），避免人工改动被下一次导入覆盖造成困惑；标题与结构由导入决定。

备选方案 A：后端引入 JavaParser 扫描仓库生成代码文档。放弃原因是新增重依赖、跨语言覆盖不足（全仓含 JS/Vue/SQL）、且与“代码 RAG 是独立系统”的既有边界冲突。
备选方案 B：只存页面正文，不存结构化块。放弃原因是丢失符号、行区间与失效判定能力，后续 RAG 无法作为结构化输入。

### 7. 权限与菜单：写操作 `wiki:*` 权限码 + 900 / 9000 段菜单

写接口加 `@PreAuthorize("@permissionChecker.has('wiki:...')")`；查询接口沿用现有“仅要求已登录”的基线，不改 `identity-access-control`。权限码：`wiki:space:list|add|edit|remove`、`wiki:doc:list|add|edit|remove`、`wiki:attachment:upload|remove`、`wiki:ast:generate`。

菜单使用未占用的 900 段：目录 `900`（`/wiki`），菜单 `901` 空间管理（`wiki/space/index`）、`902` 文档中心（`wiki/doc/index`）、`903` 代码文档（`wiki/code/index`），按钮 `9000–9009`。`component` 字符串必须与 `web/src/views/wiki/**/index.vue` 一一对应，否则动态路由静默 404。

备选方案：新增前端静态路由。放弃原因是与 `sys_menu` 动态路由重复且绕过菜单权限控制。

### 8. 手工幂等 SQL，避开 `init-permissions.sql` 的删除区间

新增 `sql/wiki-docs.sql`：`CREATE TABLE IF NOT EXISTS` 建四张表；菜单清理必须使用精确区间 —— `DELETE FROM sys_menu WHERE menu_id IN (900, 901, 902, 903)` 与 `DELETE FROM sys_menu WHERE menu_id BETWEEN 9000 AND 9009`（**不得**使用 `BETWEEN 900 AND 9099`，该区间会连带删除现有的 1000–1063 系统管理按钮权限），角色授权用 `INSERT ... SELECT ... WHERE NOT EXISTS`，保证重复执行不产生重复菜单或授权。脚本不得修改 `sql/schema.sql` 与 `sql/knowledge.sql`。

注意 `sql/init-permissions.sql:12-13` 会删除 `menu_id >= 1000` 的菜单与角色关联，**9000 段按钮权限会被它清掉**（900 段目录与菜单不受影响）。因此 `sql/wiki-docs.sql` 必须在 `init-permissions.sql` 之后执行；一旦 `init-permissions.sql` 被重跑，必须重新执行 `sql/wiki-docs.sql` 恢复 9000 段按钮权限与授权，脚本本身的可重复执行特性保证这一点成本可控。

### 9. 前端复用现有 Markdown 渲染依赖，抽出共享工具

新增 `web/src/api/wiki.js`（沿用 `@/utils/request` 的 `http` 封装与 `/api` baseURL）与 `web/src/views/wiki/{space,doc,code}/index.vue`；页面用 Vue 3 `<script setup>` + Element Plus，与 `views/knowledge/base/index.vue` 一致。

Markdown 渲染复用已装依赖 `markdown-it` + `highlight.js`，但不再新增第四份 `renderMd`：抽到 `web/src/utils/markdown.js` 并由新页面引用；是否改造现有三处重复实现留待后续变更，本变更不改动它们。

前端 Vitest 覆盖 API 参数映射、页面树/附件前端校验与 AST 导入结果处理；不引入浏览器 E2E，不新增组件挂载测试基线之外的要求。

## Risks / Trade-offs

- **[风险] 无 Flyway，SQL 靠手工执行** → 脚本必须可重复执行；迁移与回滚步骤写入本设计，执行后核对 `sys_menu`、`sys_role_menu` 与四张表结构。
- **[风险] 菜单/按钮 ID 冲突** → 已确认 900 / 9000 段未被占用；脚本仍限定 ID 区间删除再插入，并在执行后核对。
- **[风险] `init-permissions.sql` 重跑会清空 9000 段按钮权限** → 部署顺序固定为 `init-permissions.sql` → `wiki-docs.sql`；该脚本被重跑后必须补跑 `sql/wiki-docs.sql`，并在部署核对清单中检查 `wiki:*` 权限码存在。
- **[风险] 动态路由 `component` 写错会静默 404** → 菜单字符串与真实文件一一对应，完成时人工核对 `/wiki/space`、`/wiki/doc`、`/wiki/code`。
- **[风险] 无数据库自动化测试** → 页面树约束、排序、附件规则、AST 校验与失效标记全部抽为纯逻辑单测；SQL 正确性通过手工迁移核对，不作为自动化 gate。
- **[风险] AST 清单导入是批量写操作，失败可能产生半成品** → 导入在单事务内完成；字段缺失或命中排除路径时整批拒绝且不写入任何块。
- **[风险] 附件落盘与逻辑删除不一致（磁盘有文件、库无记录或反之）** → 先校验后落盘；删除时文件缺失静默完成；上传失败保证无残留文件。
- **[风险] `wiki_ast_block` 数据量可能远大于页面数** → 块表按 `(repo_id, rel_path)` 与 `block_key` 建唯一索引，查询按页面聚合，避免全表扫描。
- **[权衡] 不引入解析器运行时** → 本变更只提供导入契约，代码文档的实际产出依赖后续解析器接入；换取零新依赖、可单测与边界清晰。
- **[权衡] 不做版本历史** → 页面修订只能覆盖，历史无法回溯；后续若需要，另开变更。
- **[权衡] 不做页面级权限** → 空间内文档对所有已登录用户可见，写操作靠 `wiki:*` 权限码控制。

## Migration Plan

1. 备份现有数据库。
2. 若近期重跑过 `sql/init-permissions.sql`，先执行它，再执行 `sql/wiki-docs.sql`（顺序不可颠倒）。
3. 手工执行 `sql/wiki-docs.sql`，确认 `wiki_space` / `wiki_page` / `wiki_attachment` / `wiki_ast_block` 与 900 / 9000 段菜单、权限、角色授权写入成功；重复执行一次确认无重复菜单与授权。
4. 确认 `platform.wiki.dir` 指向的目录可写（默认 `./data/wiki/`），并将该目录纳入忽略规则。
5. 部署后端与前端；登录后确认 `/wiki/space`、`/wiki/doc`、`/wiki/code` 菜单可见且能打开。
6. 冒烟验证：创建空间 → 创建根页面与子页面 → 创建 PRD / 方案 / 会议纪要 → 上传附件并下载 → 拒绝超限与非法扩展名 → 同级同名与移动环路被拒绝 → 导入 AST 清单 → 重复导入幂等 → 移除某块后标记失效 → 尝试人工编辑 AST 页面被拒绝。
7. 核对 `kb_base` / `kb_document` / `kb_chunk` 数据与知识库检索结果未受影响。
8. 回滚：下线新前后端代码；`DROP TABLE IF EXISTS wiki_ast_block, wiki_attachment, wiki_page, wiki_space`；删除 `sys_menu` 中 900 / 9000 段及其 `sys_role_menu` 关联；清理 `./data/wiki/`。回滚不影响 `kb_*` 与其他模块数据。

## Open Questions

- 后续解析器（tree-sitter / JavaParser 或 `docs/code-rag` 管线）以何种方式调用导入入口（CLI 脚本、CI 任务或手工触发），本变更只固定导入契约。
- 是否需要为 AST 页面提供“人工备注”这类不随导入覆盖的字段，本变更不引入。
- 页面版本历史与评论的优先级，留待后续变更决定。
