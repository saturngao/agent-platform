# Proposal

## Why

平台目前只有"知识库"（上传 pdf/docx 等文件 → 解析分片 → 检索）和 JIRA Issue 描述（纯文本 textarea），用户**没有一个在平台内直接撰写、组织和阅读文档的地方**——工作文档、项目文档、团队制度只能散落在个人电脑或外部工具中，无法沉淀为团队资产。

本期引入 Confluence 定位的"知识空间"模块：空间 → 无限层级页面树 → 富文本在线编辑，附带版本历史、附件与图片，并与已有的 JIRA 项目软关联。同时为下一期"智能体结合文档作答"预留接口：页面以"净化后 HTML + 纯文本"双列存储，纯文本列可直接进入现有 `TextSplitter` → `kb_chunk` 检索管道，届时无需回头改 Wiki 模块。

## What Changes

**新增：知识空间（Wiki）模块**

- 空间管理：独立空间（唯一 `space_key`），可选关联一个 JIRA 项目；空间可见性 `PUBLIC`（全员可读、成员可写）/ `PRIVATE`（仅成员可访问）。
- 空间成员与角色：`ADMIN / MEMBER / GUEST`（复刻 JIRA 项目成员模型），创建者自动成为空间管理员。
- 页面树：无限层级（`parent_id` 自关联），支持面包屑、同级排序、子树级联逻辑删除。
- 富文本编辑：引入 wangEditor 5，内容以 HTML 存储；服务端使用 OWASP HTML Sanitizer 白名单净化后才落库。
- 双列存储：`content`（净化后 HTML，渲染用）与 `content_text`（纯文本，搜索与下期检索用）。
- 页面搜索：按标题与 `content_text` 关键词匹配，结果受空间可见性约束。
- 版本历史：每次保存生成全量版本快照，提供版本列表与查看任一历史版本（本期不含 diff 与回滚）。
- 附件与内嵌图片：统一走 `wiki_attachment`（`usage = INLINE / FILE`），存储目录与防目录穿越策略复刻 JIRA 附件。
- 菜单与权限：新增一级菜单"知识空间"（menu_id `900`，按钮 `9000+`），REST 接口以 `/api/wiki/**` 为前缀。

**修改：既有能力**

- JIRA Issue 详情页增加"相关文档"入口，跳转到所关联的知识空间（仅当 Issue 所属项目已关联空间）。

**明确不在本期范围**

评论与 @提及、实时协同编辑、版本 diff / 回滚、页面模板、标签、收藏、导出、对接 Atlassian Confluence，以及智能体结合文档作答（下一期专门处理）。

## Capabilities

### New Capabilities

- `wiki/spaces`: 知识空间的创建、维护、唯一键、可见性（PUBLIC/PRIVATE）、成员角色与访问控制，以及与 JIRA 项目的可选关联。
- `wiki/pages`: 空间内页面的无限层级树组织、富文本内容的净化存储（HTML + 纯文本双列）、乐观并发控制与关键词搜索。
- `wiki/page-versioning`: 页面每次保存生成版本快照，支持版本列表与查看历史版本内容。
- `wiki/attachments`: 页面附件与内嵌图片的上传、存储、访问与删除，含大小限制与路径安全约束。

### Modified Capabilities

- `jira/collaboration`: 新增需求——Issue 详情展示所属项目关联的知识空间入口（仅对有该空间读权限的用户可见）。

## Impact

**新增代码**

- 后端：`server/.../platform/wiki/` 新包（controller / service / entity / mapper / file / sanitize），对应 `WikiSpace`、`WikiSpaceMember`、`WikiPage`、`WikiPageVersion`、`WikiAttachment` 五张表的实体与 Mapper。
- 前端：`web/src/views/wiki/{space,page,setting}/`、`web/src/api/wiki.js`、公共富文本编辑器组件（wangEditor 封装）。
- SQL：新增 `sql/wiki-module.sql`（幂等 `CREATE TABLE IF NOT EXISTS` + 菜单 `900` 段 + 按钮权限 + 角色授权）。
- JIRA Issue 详情页：增加"相关文档"入口。

**新增依赖**

- 后端 `pom.xml`：`com.googlecode.owasp-java-html-sanitizer:owasp-java-html-sanitizer`（服务端 HTML 净化）。
- 前端 `package.json`：`@wangeditor/editor` + `@wangeditor/editor-for-vue@next`（Vue 3 富文本编辑器）。

**不受影响**

- 现有知识库（`kb_*`）与 `ChatModeRunner` 不改动；页面内容**不会**在本期进入 `kb_chunk`，智能体检索注入行为保持原样。
- JIRA 模块除 Issue 详情页新增一个入口外无改动；`jira_project` 表不新增列，关联关系仅存于 `wiki_space.jira_project_id`。
- `application.yml` 的 multipart 限制（单文件 60MB / 单请求 120MB）沿用，不新增配置项。

**已知既有问题（不在本期处理）**

`sql/lowcode-upgrade.sql` 的工具中心菜单（`800`/`8000`/`8010`）与 `sql/jira-module.sql` 的 JIRA 菜单 ID 冲突。本模块菜单 ID 使用 `900` 段以避开该冲突区。
