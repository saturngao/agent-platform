# Design

## Context

动机参见 `proposal.md` - Why。影响方案选择的现状与约束：

- **后端**：Spring Boot 3.2.5 + MyBatis-Plus 3.5.7，JDK 17（可用 `record`、`List.of()`、`Stream.toList()`）。实体继承 `BaseEntity`（`createBy/createTime/updateBy/updateTime` 由 `AuditMetaObjectHandler` 自动填充），逻辑删除统一 `@TableLogic(value="0", delval="2")`，`application.yml` 全局 `logic-delete-value: 2`。
- **权限体系**：双层。菜单/按钮层走 `@PreAuthorize("@permissionChecker.has('xxx')")`（超管自动放行）；资源层各模块自管，JIRA 的做法是 `JiraProjectServiceImpl` 内 `assertProjectAdmin()` / `requireProject()` 一类私有方法，基于 `jira_project_member` 判定。
- **附件存储**：`JiraAttachmentStore` 以 `platform.upload.path`（默认 `./uploads`）为根，目录 `{root}/jira/{projectId}/{issueId}/{uuid}.{ext}`，存储名由服务端生成，`resolve()` 强制路径落在 `jira/` 子树内。下载接口按 ID 查库取 `store_path`，`Content-Disposition` 保留原名。
- **前端**：Vue 3.4 + Element Plus 2.7 + Vite 5。菜单由后端 `sys_menu` 驱动动态注入（`component` 字段指向 `views/` 下的路径）；需要 URL 参数的页面走**静态路由**（如 `/jira/issue/detail/:issueId` 在 `router/index.js` 中硬编码）。渲染侧目前只有 `markdown-it`（`html:false`），无富文本编辑器。
- **JIRA 关联**：`jira_project` 表不改，关联只存 `wiki_space.jira_project_id`。JIRA 删除为逻辑删除，不做外键。
- **Multipart 限制**：全局单文件 60MB / 单请求 120MB，直接沿用。
- **菜单 ID 现状**：`800/8000/8010` 被 JIRA 与工具中心重复占用（既有问题）。本模块整体使用 `900` 段。

## Goals / Non-Goals

**Goals:**

- 五张新表 + 一个后端包 + 一套前端视图，结构与 JIRA 模块平行，使熟悉 JIRA 代码的人零成本上手。
- 页面内容"净化后 HTML + 纯文本"双列落库，纯文本列成为下一期智能体检索的稳定输入。
- 资源级权限（空间可见性 + 成员角色）在一个地方集中判定，所有 Wiki 接口经同一入口，不散落在各 Service。
- HTML 净化为**写入时一次**，读路径零成本；读路径信任库内 HTML。

**Non-Goals:**

- 不实现评论、协同编辑、版本 diff/回滚、模板、标签、收藏、导出（见 proposal）。
- 不把页面内容写入 `kb_chunk`，不改 `ChatModeRunner`；本期只保证 `content_text` 可被现有 `TextSplitter` 直接消费。
- 不做全文索引（FULLTEXT / 外部搜索引擎）。本期搜索用 `LIKE`，数据量上来后再演进。
- 不修复既有的菜单 ID 冲突。

## Decisions

### D1. 包与表结构：`wiki` 包，前缀 `wiki_`

```
wiki_space           空间            space_key 唯一  visibility  jira_project_id
wiki_space_member    成员            (space_id, user_id) 唯一  role
wiki_page            页面            parent_id  content  content_text  version
wiki_page_version    版本快照        (page_id, version) 唯一
wiki_attachment      附件/图片       usage INLINE/FILE
```

备选是把页面塞进 `kb_document` 加 `is_wiki` 标记。否决：`kb_document` 的字段（`file_type`、`parse_status`、`store_path`）全部围绕"上传文件"建模，塞进去一半字段无意义，且知识库与 Wiki 的权限模型完全不同。

**为什么 `wiki_space_member` 不复用 `jira_project_member`**：空间可独立于 JIRA 项目存在，且角色语义（空间管理员 vs 项目管理员）不应耦合；独立表 + 相同的列形态是最低成本的复用。

### D2. 权限判定集中到 `WikiAccessService`

一个无状态服务，提供 `canRead(spaceId)` / `requireRead(spaceId)` / `requireWrite(spaceId)` / `requireAdmin(spaceId)`，内部规则：

```
superAdmin            -> 全部放行
space.visibility PUBLIC + 已登录     -> read 放行
member.role in {ADMIN, MEMBER}       -> read + write
member.role == GUEST                 -> read
otherwise                            -> deny
```

所有 Wiki 的 Controller / Service 经此入口，避免"列表接口过滤了、附件下载忘了"这类漏洞。备选是像 JIRA 一样把 `assert*` 散在各 ServiceImpl；否决，因为 Wiki 的读权限比 JIRA 多一个 PUBLIC 分支，散落更易漏。

**空间列表过滤**在 SQL 层完成：`visibility='PUBLIC' OR space_id IN (当前用户成员空间)`，避免先查全量再内存过滤。

### D3. HTML 净化：OWASP Java HTML Sanitizer，写入时白名单

引入 `com.googlecode.owasp-java-html-sanitizer`。用 `PolicyFactory` 定义白名单，覆盖 wangEditor 会产出的标签：`p h1-h6 ul ol li table thead tbody tr td th strong b em i u s code pre blockquote a img hr br span div`。属性仅放行：`a[href|target|rel]`（强制 `rel="noopener noreferrer"`）、`img[src|alt|width|height]`、`td/th[colspan|rowspan]`、`code[class]`（语言标识）。`style` 属性**不放行**（`expression()` 与 `url(javascript:)` 风险，且第一期不需要自定义样式）。协议白名单 `http/https` 加站内相对路径（内嵌图片是 `/api/wiki/attachment/...` 相对地址）。

净化器实例在 `@Configuration` 里作为单例 Bean 构建（`PolicyFactory` 构建有成本，不应每次请求重建）。

备选 Jsoup `Whitelist`：也能做，但 OWASP 的策略是以"策略对象"显式声明的，审计更直观；两者都可行，选 OWASP 是因为其 policy 定义即文档。

### D4. 纯文本派生：服务端从净化后 HTML 剥标签，用 OWASP 自带文本化器

`content_text` 由**净化后的 HTML** 派生，**不信任客户端传来的纯文本**（spec 场景已约束）。项目依赖链中**没有 Jsoup**（`pom.xml` 与源码均无 `org.jsoup`），因此不引入新的 HTML 解析库，直接用 OWASP Sanitizer 自带的 `HtmlChangeTextGenerator`（与净化器同一份 `PolicyFactory`，输入即净化后 HTML）生成文本。

块级标签间的换行由 `HtmlChangeTextGenerator` 的文本产出决定；若实测表格单元格之间缺少分隔，再在 `TextSource` 之上补一层轻量后处理（把 `</td>`、`</th>` 对应位置替换为制表符）。**以单测为准**：固定一条"表格 + 段落"的净化后 HTML，断言 `content_text` 的期望字符串，再决定是否需要后处理。

### D5. 并发控制：`version` 字段做乐观锁

`wiki_page.version` 既是对外版本号，也是乐观锁。保存 SQL 为 `UPDATE wiki_page SET ..., version = version + 1 WHERE page_id = ? AND version = ?`，影响行数为 0 即冲突。**不用** MyBatis-Plus `@Version` 注解：它要求实体字段原值回写，与"版本号要进版本快照表"的逻辑纠缠，手写一条 SQL 更清晰。

### D6. 页面树：`parent_id` 自关联，不做 `ancestors` 路径

`sys_dept` 用了 `ancestors` 祖级路径便于"查所有后代"。本期页面的后代查询只有"级联删除"与"移到子孙下检测"两处，且单空间页面量级在千以内，**递归查询**（先查直接子级，再逐层）足够。备选是存 `ancestors` 字段；否决：每次移动页面都要更新整棵子树的路径，写放大且易出错，收益只在"一次查询拿全树"。

面包屑：按 `parent_id` 向上回溯到根，层级通常 <10，循环查询可接受。

**防环**：移动时沿目标父节点向上回溯，若遇到自身即拒绝。

### D7. 搜索：`LIKE` 匹配 `title` 与 `content_text`

`WHERE (title LIKE %kw% OR content_text LIKE %kw%) AND space_id IN (可见空间)`。`content_text` 不含标签，天然避免"搜 table 命中所有带表格页面"。`title` 建普通索引（`LIKE '%kw%'` 用不上索引，但保留给前缀匹配场景）；本期不建 FULLTEXT——MariaDB/MySQL 5.7 的 FULLTEXT 对中文分词支持不一致，README 明确要兼容 MySQL 5.7。

### D8. 附件：复刻 `JiraAttachmentStore`，目录 `wiki/{spaceId}/{pageId}/`

新建 `WikiAttachmentStore`，与 `JiraAttachmentStore` 结构一致但根目录为 `{root}/wiki/`，`resolve()` 强制落在 `wiki/` 子树。不抽公共基类——两个类各 80 行，抽象的收益低于耦合的风险。

图片在编辑器内的 `src` 存为站内相对地址 `/api/wiki/attachment/view/{attachmentId}`，读取接口按 ID 查库并经 `WikiAccessService.requireRead()`。注意：`content` 在净化时必须放行 `img[src]` 的相对路径，策略里协议白名单要允许相对地址（OWASP 默认允许 `toSanitize` 无协议的 URL，需在 policy 中确认）。

**为什么图片不走静态资源映射**：静态映射绕过 Spring Security 的资源级判定，PRIVATE 空间的图片会泄露。

### D9. 前端：wangEditor 5 封装为公共组件

`@wangeditor/editor` + `@wangeditor/editor-for-vue@next`（Vue 3 版本）。项目约定是**公共组件就近放在模块目录下**（如 `views/jira/issue/components/`、`views/workflow/designer-v2/components/`），没有全局 `components/` 目录，因此封装为 `web/src/views/wiki/components/RichTextEditor.vue`，`v-model:html` + `upload-url` props，内部处理图片上传回调（wangEditor 的 `customUpload` 转发到 `/api/wiki/attachment/upload` 并把返回的 `viewUrl` 写回 `src`）。组件在 `onBeforeUnmount` 时**必须**销毁编辑器实例（wangEditor 明确要求，否则内存泄漏）。

页面阅读视图用 `v-html` 渲染 `content`（服务端已净化）。渲染容器加 `class="wiki-content"` 并配作用域样式，让表格/代码块/图片在阅读区有合理宽度与换行。

### D10. 路由与菜单

- 一级菜单 `900 知识空间` → `/wiki`；子菜单 `9000 空间列表`（`wiki/space/index`）、`9001 空间设置`（`wiki/setting/index`，可从列表进入，`visible=1` 隐藏）。
- 页面阅读/编辑需要 `spaceKey` + `pageId`，走**静态路由** `/wiki/page/:spaceKey/:pageId`（Layout 下），与 `/jira/issue/detail/:issueId` 同模式。
- 编辑态用同一页面的 `?mode=edit` 查询参数切换，不另开路由，避免编辑器实例在路由切换时重复创建。

### D11. 版本快照：与页面保存同一事务

`WikiPageServiceImpl.save()` 在 `@Transactional` 内：校验权限 → 校验版本号 → 净化 → 派生纯文本 → `UPDATE` 页面（乐观锁） → `INSERT` 版本快照。任一步失败整体回滚，满足"保存失败不留快照"。

版本快照表**不存** `space_id`，查询经 `page_id` 关联；但为了"删除空间级联删除版本"的效率，在 `wiki_page_version` 上冗余 `space_id` 并建索引。权衡：多一列 BIGINT，换取级联操作一条 SQL 完成。

### D12. SQL 脚本：`sql/wiki-module.sql`，幂等

与 `jira-module.sql` 同风格：`CREATE TABLE IF NOT EXISTS` + `DELETE FROM sys_role_menu/sys_menu WHERE menu_id IN (900 段)` 后重插 + `INSERT ... SELECT` 授权给 role_id 1（超管）。不使用 `DROP TABLE`（`knowledge.sql` 用了 DROP，重跑会丢数据，不复制这个做法）。

## Risks / Trade-offs

- **[wangEditor 包体积约 500KB+，首屏加载变慢]** → 仅在 `RichTextEditor.vue` 内动态 `import()`，阅读视图不加载编辑器代码。
- **[`LIKE '%kw%'` 在页面量大时全表扫]** → 本期可接受（单空间千级页面）；`wiki_page` 上 `(space_id, del_flag)` 索引先把范围缩到单空间。后续若变慢，演进方向是 FULLTEXT 或外部搜索引擎，`content_text` 列已经是干净的输入。
- **[净化策略过严，用户粘贴的内容被削]** → 策略以 wangEditor 实际产出为准，实现时用真实编辑器输出做单测样本；`style` 不放行是有意为之，第一期接受"无法自定义字体颜色"的限制。
- **[相对路径 `img[src]` 被净化器误删]** → OWASP 策略需显式允许无协议 URL；在单测里固定一条"内嵌图片保留"的用例。
- **[菜单 `900` 段未来再被别的模块占用]** → 在 `wiki-module.sql` 头部注释里标明段归属；无法从机制上防止，只能靠约定。
- **[`content_text` 与 `content` 可能不一致（如手工改库）]** → 两者只经 `WikiPageServiceImpl.save()` 写入，不暴露单独修改纯文本的接口。
- **[JIRA Issue 详情页的"相关文档"需要跨模块查询空间]** → 由 `wiki` 包提供一个 `WikiSpaceService.findByJiraProject(projectId)` + `canRead` 的只读方法，JIRA 侧只调用不反向依赖 Wiki 内部实现。

## Migration Plan

1. 执行 `sql/wiki-module.sql`（幂等，可重复执行）。
2. 后端 `mvn package`，确认 OWASP 依赖下载成功；启动。
3. 前端 `npm install` 安装 wangEditor，`npm run build`。
4. 验证：超管登录可见"知识空间"菜单；创建空间 → 建页面 → 插入图片与表格 → 保存 → 刷新后内容一致；版本历史出现版本 1。

**回滚**：本变更全部为新增（新表、新包、新菜单、新前端路由），不修改既有表与既有接口。回滚即：删除 `sys_menu` 中 `900` 段菜单、下线前端 Wiki 路由；`wiki_*` 表保留不影响其他模块。

## Open Questions

- 页面阅读页是否需要"目录（TOC）侧栏"（从 `h1-h6` 自动生成）？不影响本期任务拆分，可在实现阅读页时顺手加，或留到下一期。
