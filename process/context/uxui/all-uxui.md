---
name: context:all-uxui
description: "前端依赖、页面布局、动态路由与渲染约定 — the uxui group entrypoint/router"
keywords: uxui, 前端, frontend, Vue, Element Plus, layout, 路由, router, Markdown, SCSS
related: []
date: 09-12-26
---

# UXUI Context

本文件是 agent-platform 的 UXUI 上下文入口。当任务涉及前端依赖、页面布局、路由与组件映射、Markdown 渲染、SCSS 变量或 UI 组件结构时，请在 `process/context/all-context.md` 之后读取本文件。

---

## Scope

本组覆盖：

- 前端依赖与全局注册：Vue 3.4.38、Vite 5.4、Vue Router 4.4、Pinia 2.1、Element Plus 2.7.8、Vue Flow 1.41、ECharts 5.5、markdown-it 14、highlight.js 11、sass 1.77，Node >=18；`web/src/main.js` 全局注册 Element Plus（中文 locale）与全部 Element Plus 图标。
- 页面域与布局：`web/src/views` 32 个 `.vue`（原有 23 个 + `pm` 5 个页面与 1 个议题详情抽屉 + `wiki` 3 个页面；system 7、llm 3、workflow 3、agent 2、work 3、skill 1、knowledge 1、dashboard 1、login 1、error/404 1、pm 6、wiki 3）；连同 `web/src/layout` 7 个与 `web/src/App.vue`，`web/src` 共 40 个 `.vue`，分布在 36 个目录。
- 动态路由：`AuthController.java:152-157` 下发 `RouterVO.component` 字符串，`web/src/stores/modules/permission.js:7-33` 用 `import.meta.glob('/src/views/**/*.vue')` 映射，目录形式补 `/index.vue`，失败回退 404；`buildRoute()` 用路径派生唯一名，避免后端 `name` 重复互相覆盖。`sql/project-management.sql` 的 `pm/project/index`、`pm/backlog/index`、`pm/board/index`、`pm/sprint/index`、`pm/issue/index` 均已命中真实页面，不新增静态路由。`sql/wiki-docs.sql` 的目录 900（`/wiki`）与菜单 901–903 的 `component` 分别为 `wiki/space/index`、`wiki/doc/index`、`wiki/code/index`，与 `web/src/views/wiki/{space,doc,code}/index.vue` 一一对应，同样不新增静态路由。
- Markdown 渲染与样式：三处 `new MarkdownIt(...)` 经 `v-html` 注入 `.md-body`；另有共享工具 `web/src/utils/markdown.js`（`renderMarkdown` / `markdownIt`）复用已装的 `markdown-it` + `highlight.js`，供 `wiki/doc/index.vue` 使用；三处既有页面内实现保持不变。`web/src/styles` 下的 SCSS `@use`、design tokens 与 Element Plus 变量覆盖。
- 已知债：首页统计硬编码、巨型组件、前端未消费 `userStore.permissions` 做按钮级控制、`renderMd` 重复三份（共享工具已抽出但既有三处未改造）。

本组不覆盖：

- 后端鉴权与令牌逻辑：属于 auth 组。
- 数据库表与 SQL：属于 database 组。
- 测试策略与测试补齐计划：属于 tests 组。

## Read When

在以下任务中读取本入口：

- 新增页面、修改布局、调整菜单路由或排查动态路由加载失败。
- 修改 `web/package.json` 依赖、Element Plus 全局注册、中文 locale 或图标注册。
- 修改 Markdown 渲染、代码高亮、`.md-body` 样式或 XSS 相关约定。
- 新增或调整 `web/src/views/wiki/**` 页面、`web/src/api/wiki.js` 或共享工具 `web/src/utils/markdown.js`。
- 修改 SCSS 变量、Element Plus 主题覆盖或侧边栏样式。
- 评估组件拆分、首页假数据替换、按钮级权限控制或前端测试补齐。

## Quick Routing

本组暂无更深文档，入口即全部内容；需要细节时直接读下列源码路径：

- 依赖与入口：`web/package.json`、`web/src/main.js`。
- 布局与组件：`web/src/layout/index.vue`、`web/src/layout/components/AppLink.vue`、`web/src/layout/components/AppMain.vue`、`web/src/layout/components/Navbar.vue`、`web/src/layout/components/Sidebar/index.vue`、`web/src/layout/components/Sidebar/Logo.vue`、`web/src/layout/components/Sidebar/SidebarItem.vue`。
- 页面与动态路由：`web/src/views/**/*.vue`、`server/src/main/java/com/aip/platform/security/AuthController.java:152-157`、`web/src/stores/modules/permission.js:7-33`、`web/src/permission.js`、`web/src/router/index.js`。
- 项目管理页面：`web/src/api/pm.js`、`web/src/views/pm/{project,backlog,board,sprint,issue}/index.vue`、`web/src/views/pm/components/IssueDetailDrawer.vue`、`web/src/views/pm/board/boardState.js`；页面只调用 `/api/pm/**`，通过 `sys_menu` 动态路由暴露。
- 知识文档页面：`web/src/api/wiki.js`、`web/src/views/wiki/space/index.vue`、`web/src/views/wiki/doc/index.vue`、`web/src/views/wiki/code/index.vue`，以及 `web/src/views/wiki/doc/pageTree.js` 与 `web/src/views/wiki/doc/attachmentRule.js` 两个纯函数模块；页面只调用 `/api/wiki/**`，通过 `sql/wiki-docs.sql` 写入的 900/901–903 菜单动态暴露。
- Markdown：`web/src/views/agent/chat/index.vue:87-99`、`web/src/views/skill/list/index.vue:647-659`、`web/src/views/work/summary/index.vue:245-257`、`server/src/main/java/com/aip/platform/work/util/MiniMarkdown.java:16`；共享工具 `web/src/utils/markdown.js`。
- 样式：`web/src/styles/variables.scss`、`web/src/styles/index.scss`、`web/src/styles/sidebar.scss`。

## Source Paths

- `web/package.json`：Vue 3.4.38、Vite 5.4、Vue Router 4.4、Pinia 2.1、Element Plus 2.7.8、Vue Flow 1.41、ECharts 5.5、markdown-it 14、highlight.js 11、sass 1.77；无 DOMPurify / sanitize 依赖。
- `web/src/main.js`：全局注册 Element Plus（中文 locale）与全部 Element Plus 图标，并引入全局样式。
- `web/src/views/system/user/index.vue`、`web/src/views/system/role/index.vue`、`web/src/views/system/menu/index.vue`、`web/src/views/system/dept/index.vue`、`web/src/views/system/post/index.vue`、`web/src/views/system/dict/index.vue`、`web/src/views/system/config/index.vue`：7 个 RBAC 页面。
- `web/src/views/llm/model/index.vue`、`web/src/views/llm/provider/index.vue`、`web/src/views/llm/calllog/index.vue`：3 个模型配置中心页面。
- `web/src/views/workflow/list/index.vue`、`web/src/views/workflow/designer/index.vue`、`web/src/views/workflow/instance/index.vue`：3 个工作流页面，其中 `designer` 在动态路由中为隐藏路由。
- `web/src/views/agent/list/index.vue`、`web/src/views/agent/chat/index.vue`：2 个智能体页面，其中 `chat` 为隐藏路由。
- `web/src/views/work/task/index.vue`、`web/src/views/work/log/index.vue`、`web/src/views/work/summary/index.vue`、`web/src/views/skill/list/index.vue`、`web/src/views/knowledge/base/index.vue`、`web/src/views/dashboard/index.vue`、`web/src/views/login.vue`、`web/src/views/error/404.vue`：其余业务与基础页面。
- `web/src/views/wiki/space/index.vue`：空间管理页（列表分页、新增/编辑/删除），调用 `listWikiSpaces` / `addWikiSpace` / `editWikiSpace` / `delWikiSpace`。
- `web/src/views/wiki/doc/index.vue`：文档中心页（空间选择、页面树、正文查看与编辑、附件上传/下载/删除），引用 `./pageTree`（`buildPageTree`、`findSiblingDuplicate`）、`./attachmentRule`（`createAttachmentRule`、`validateAttachment`、`formatFileSize`）与 `@/utils/markdown` 的 `renderMarkdown`，正文与预览经 `v-html` 注入 `.md-body`。
- `web/src/views/wiki/code/index.vue`：代码文档页（AST 清单导入与代码块列表），调用 `listWikiSpaces` / `listWikiPages` / `listWikiAstBlocks` / `importWikiAstManifest`；三个页面均为 Vue 3 `<script setup>` + Element Plus，不新增静态路由。
- `web/src/api/wiki.js`：Wiki 文档中心 API 封装，沿用 `@/utils/request` 的 `http` 与 `/api` baseURL，字段用 camelCase；覆盖空间（`/wiki/space/**`）、页面（`/wiki/page/**`，含 `tree` / `move` / `order`）、附件（`/wiki/attachment/**`，上传为 multipart + `onUploadProgress` + 300s 超时，下载 `responseType: 'blob'`）与 AST（`/wiki/ast/import`、`/wiki/ast/block/list`）。
- `web/src/utils/markdown.js`：共享 Markdown 渲染工具，复用已装的 `markdown-it` + `highlight.js`，导出 `renderMarkdown(text)`（空输入返回空串）、`markdownIt` 实例与默认导出；配置 `html: false`、`linkify: true`、`breaks: true`，`highlight` 命中语言时输出 `<pre class="hljs"><code>`，否则退回 `md.utils.escapeHtml(code)`。现有三处页面内 `renderMd` 未被改动。
- `web/src/layout/index.vue`、`web/src/layout/components/AppLink.vue`、`web/src/layout/components/AppMain.vue`、`web/src/layout/components/Navbar.vue`、`web/src/layout/components/Sidebar/index.vue`、`web/src/layout/components/Sidebar/Logo.vue`、`web/src/layout/components/Sidebar/SidebarItem.vue`：主布局、导航、侧边栏与应用主体。
- `server/src/main/java/com/aip/platform/security/AuthController.java:152-157`：后端下发 `RouterVO.component` 字符串。
- `web/src/stores/modules/permission.js:7-33`：`import.meta.glob('/src/views/**/*.vue')` 组件映射，目录补 `/index.vue`，失败回退 404，`buildRoute()` 用路径派生唯一名。
- `web/src/permission.js` 与 `web/src/router/index.js`：路由守卫、白名单、`constantRoutes`、隐藏路由与 `notFoundRoute`。
- `web/src/views/agent/chat/index.vue:87-99`、`web/src/views/skill/list/index.vue:647-659`、`web/src/views/work/summary/index.vue:245-257`：三处 `new MarkdownIt({ html: false, linkify: true, breaks: true, highlight })`，经 `v-html` 注入 `.md-body`，fallback 用 `md.utils.escapeHtml(code)`；`linkify: true` 未配置 `noopener`。
- `server/src/main/java/com/aip/platform/work/util/MiniMarkdown.java:16`：服务端 Markdown 约定注明输入先做 HTML 转义以防 XSS；前端安全性依赖 `html:false` 与转义，没有 DOMPurify。
- `web/src/styles/variables.scss`、`web/src/styles/index.scss`、`web/src/styles/sidebar.scss`：SCSS `@use`，`variables.scss:48` 起覆盖 Element Plus 变量，由 `main.js` 全局引入。
- 判定说明：严格按名为 `components` 的目录，只有 `web/src/layout/components`（含 `Sidebar` 子目录）一处，没有共享 `web/src/components`；但按 design system 口径，Element Plus 全局组件体系、31 个 `.vue` 分布在 27 个目录、SCSS design tokens 同时存在，满足 canonical 组条件，后续审计不要仅凭缺少共享 components 目录误判。

## Update Triggers

在以下变化发生时更新本组：

- 前端依赖版本、构建工具、Node 要求或全局组件注册方式变化。
- 页面、布局、动态路由映射、隐藏路由或 404 回退规则变化。
- Markdown 渲染配置、代码高亮、XSS 防护方式或 `.md-body` 注入方式变化。
- `web/src/utils/markdown.js` 共享工具被既有三处 `renderMd` 复用，或 `web/src/views/wiki/**` 页面、`web/src/api/wiki.js` 的接口契约变化。
- `sql/wiki-docs.sql` 中 900 / 901–903 的 `path` 与 `component` 字符串变化（写错会静默回落 404）。
- SCSS 文件、design tokens、Element Plus 变量覆盖或全局样式引入变化。
- 首页硬编码数据被替换、巨型组件拆分、`userStore.permissions` 按钮级控制落地或 `renderMd` 被抽取。
- 本组内容增长到需要拆分为更深文档时。
