# Tasks

## 1. 数据库与依赖准备

- [x] 1.1 创建 `sql/wiki-module.sql`：`CREATE TABLE IF NOT EXISTS` 五张表（`wiki_space`、`wiki_space_member`、`wiki_page`、`wiki_page_version`、`wiki_attachment`，含 design D1/D11 约定的索引与唯一键）、菜单 `900/9000/9001`、按钮 `9000+`、超管角色授权；头部注释标明"菜单 ID 900 段归知识空间模块"。验证：在 MariaDB 上执行两次均成功且无报错，`SELECT menu_id FROM sys_menu WHERE menu_id IN (900,9000,9001)` 返回 3 行
- [x] 1.2 在 `server/pom.xml` 添加 `owasp-java-html-sanitizer` 依赖（版本属性放入 `<properties>`，与现有风格一致）。验证：`mvn -q -f server/pom.xml dependency:resolve` 成功，无依赖冲突
- [x] 1.3 在 `web/package.json` 添加 `@wangeditor/editor` 与 `@wangeditor/editor-for-vue`（Vue 3 对应版本）。验证：`npm install` 成功，`npm ls @wangeditor/editor @wangeditor/editor-for-vue` 无 `UNMET` 依赖

## 2. HTML 净化与文本派生（后端基础）

- [x] 2.1 新建 `wiki/sanitize/WikiHtmlSanitizer`：以 `PolicyFactory` 定义白名单（design D3：允许的结构标签、受限属性、`a[href|target|rel]` 强制 `rel="noopener noreferrer"`、`img[src|alt|width|height]`、协议白名单 http/https + 站内相对路径、`style` 不放行），作为 `@Configuration` 中的单例 Bean。验证：编译通过，`WikiHtmlSanitizer` 可被注入
- [x] 2.2 实现纯文本派生：以 OWASP `HtmlChangeTextGenerator` 从净化后 HTML 生成 `content_text`；若表格单元格之间缺少分隔则补 `</td>`→制表符的后处理。验证：单测 `WikiHtmlSanitizerTest` 通过，断言以下用例：`<script>alert(1)</script>` 被移除、`<img src="/x.png" onerror="alert(1)">` 的 `onerror` 被移除且 `src` 保留、表格/代码块/加粗/列表完整保留、相对路径 `img[src]` 不被删除、`<p>你好 <strong>世界</strong></p>` 的文本为"你好 世界"、表格各单元格文本之间有分隔符

## 3. 空间与成员（后端）

- [x] 3.1 新建 `wiki` 包下的实体与 Mapper：`WikiSpace`、`WikiSpaceMember`（`@TableLogic`、`BaseEntity`、唯一键对齐 1.1 的表）。验证：编译通过，Mapper 扫描无报错（启动日志无 `Invalid bound statement`）
- [x] 3.2 新建 `WikiAccessService`（design D2）：`canRead` / `requireRead` / `requireWrite` / `requireAdmin`，规则为超管全放行、PUBLIC 可读、ADMIN/MEMBER 可写、GUEST 只读、其余拒绝。验证：单测覆盖"非成员读 PUBLIC 放行""非成员读 PRIVATE 拒绝""GUEST 写拒绝""MEMBER 写放行""超管全放行"五条规则
- [x] 3.3 实现 `WikiSpaceService`：创建（校验 `space_key` 唯一与格式 `^[A-Za-z0-9]{2,16}$`，大小写不敏感查重，创建者自动 ADMIN）、编辑、逻辑删除（级联页面/版本/附件记录）、列表（SQL 层过滤 `visibility='PUBLIC' OR space_id IN (用户成员空间)`）、关联 JIRA 项目（校验该项目未被其他空间关联；JIRA 项目删除后关联信息返回空）。验证：单测 `WikiSpaceServiceTest` 覆盖键重复被拒、键格式非法被拒、级联删除、列表对非成员隐藏 PRIVATE 空间、同一 JIRA 项目二次关联被拒
- [x] 3.4 实现成员管理（增删改角色，仅 ADMIN 可操作）与 `WikiSpaceController`（`/api/wiki/space/**`，`@PreAuthorize` 按钮权限 `wiki:space:add/edit/remove`，REST 双映射风格与 `JiraProjectController` 一致）。验证：`mvn -f server/pom.xml test` 全部通过；启动后用 `curl` 创建空间返回 200，重复键返回业务错误

## 4. 页面与版本（后端）

- [x] 4.1 新建 `WikiPage`、`WikiPageVersion` 实体与 Mapper，`WikiPage.version` 不用 `@Version`（design D5）。验证：编译通过
- [x] 4.2 实现 `WikiPageService.save()`：`@Transactional` 内校验权限 → 校验乐观锁 → 净化 → 派生纯文本 → `UPDATE ... WHERE page_id=? AND version=?` → `INSERT` 版本快照；影响行数为 0 抛"页面已被他人修改，请刷新后重试"。验证：单测覆盖首次保存生成版本 1、编辑递增版本、版本冲突被拒且不覆盖他人修改、事务回滚不留快照
- [x] 4.3 实现页面树操作：面包屑（沿 `parent_id` 回溯）、子级列表（带排序）、移动（防环：沿目标父节点向上回溯遇到自身则拒绝）、同级排序、级联逻辑删除子树。验证：单测覆盖四层嵌套面包屑为 `A / B / C / D`、移动到自身子节点下被拒、删除含 7 个节点的子树后全部不可见
- [x] 4.4 实现搜索（`LIKE` 匹配 `title` + `content_text`，SQL 层叠加可见空间过滤，可限定 `spaceId`）。验证：单测覆盖命中纯文本、搜"table"不命中仅含表格的页面、非成员搜索结果不含 PRIVATE 空间页面
- [x] 4.5 实现 `WikiPageController`（`/api/wiki/page/**`：create / update / detail / tree / breadcrumb / move / sort / search / versions / version/{v} / delete），读接口经 `requireRead`、写接口经 `requireWrite` + 按钮权限。验证：`mvn -f server/pom.xml test` 全部通过；启动后 `curl` 走通"建页面→改页面→查版本列表→查版本 1"

## 5. 附件与图片（后端）

- [x] 5.1 新建 `WikiAttachment` 实体与 Mapper，新建 `WikiAttachmentStore`（复刻 `JiraAttachmentStore`，根目录 `{root}/wiki/`，目录 `wiki/{spaceId}/{pageId}/{uuid}.{ext}`，`resolve()` 强制落在 `wiki/` 子树）。验证：单测 `WikiAttachmentStoreTest` 覆盖 `../../etc/passwd` 不按原路径落盘、`resolve("jira/../x")` 被拒
- [x] 5.2 实现 `WikiAttachmentService` 与 `WikiAttachmentController`（`/api/wiki/attachment/**`：upload / list / download / view / delete；`usage` 区分 INLINE/FILE；上传与删除经 `requireWrite`，下载与查看经 `requireRead`；下载 `Content-Disposition` 保留原名）。验证：单测覆盖上传成功、超 60MB 拒绝、GUEST 上传被拒、非成员读 PRIVATE 空间图片被拒、删除后下载返回不存在

- [x] 5.3 在 `README.md` 第五节"目录结构"中补充 `wiki/` 包与 `wiki-module.sql`，在"快速开始"的 SQL 执行列表中加入 `wiki-module.sql`。验证：文档中的 SQL 命令可按原样执行成功

## 6. 前端：空间与页面

- [x] 6.1 新建 `web/src/api/wiki.js`（space / member / page / attachment 全部接口）。验证：`npm run build` 成功
- [x] 6.2 新建 `views/wiki/space/index.vue`（空间列表卡片、创建/编辑对话框、可按名称搜索）与 `views/wiki/setting/index.vue`（空间信息、可见性、关联 JIRA 项目下拉、成员管理表格）。验证：`npm run dev` 后超管登录可见"知识空间"菜单，可创建 PUBLIC/PRIVATE 空间并关联 JIRA 项目
- [x] 6.3 新建 `views/wiki/page/index.vue`：左侧页面树（`el-tree`，支持拖拽排序与移动、右键/按钮新建子页）、右侧阅读区（面包屑、标题、`v-html` 渲染 `content`、最后编辑信息、版本历史抽屉、附件列表）；在 `router/index.js` 添加静态路由 `/wiki/page/:spaceKey/:pageId`。验证：页面树正确展示多层嵌套，面包屑可点击导航
- [x] 6.4 新建 `views/wiki/components/RichTextEditor.vue`（wangEditor 封装，`v-model:html`，`customUpload` 上传图片到 `/api/wiki/attachment/upload` 并回写 `viewUrl`，`onBeforeUnmount` 销毁实例）；阅读视图不加载编辑器代码（动态 `import()`）。验证：在页面内插入图片与表格并保存，刷新后内容与图片一致
- [x] 6.5 实现编辑态：同一路由 `?mode=edit` 切换，含标题输入、修改说明输入、保存/取消；保存冲突时提示"页面已被他人修改，请刷新后重试"。验证：两个浏览器同时编辑同一页面，后保存者收到冲突提示且先保存者内容不被覆盖
- [x] 6.6 实现页面搜索入口（空间内搜索框 + 结果列表：标题、面包屑、更新时间）与版本历史查看（抽屉中点击某版本只读展示并标注"版本 N（历史版本）"）。验证：搜索"table"不命中仅含表格的页面；查看版本 2 显示的是当时内容

## 7. JIRA 联动与集成验证

- [x] 7.1 在 `jira/issue/detail/index.vue` 增加"相关文档"入口：仅当 Issue 所属项目已关联空间且当前用户有该空间读权限时显示，点击跳转 `/wiki/page/:spaceKey`（或空间首页）。后端由 `wiki` 包提供 `findByJiraProject(projectId)` 只读方法供 JIRA 侧调用。验证：已关联 PUBLIC 空间的 Issue 显示入口；关联 PRIVATE 空间时非成员看不到入口；未关联时不显示
- [x] 7.2 端到端验证并更新文档：执行 `sql/wiki-module.sql` → 启动后端 → `npm run build` 前端，走通"创建空间 → 建多层页面 → 富文本（图片+表格+代码块）→ 版本历史 → 搜索 → JIRA 入口"；确认知识库检索与智能体对话（未绑定空间）行为不变。验证：`mvn -f server/pom.xml test` 全绿，`npm run build` 成功，上述流程手工走通并在 `README.md` 第二节新增"10. 知识空间（Wiki）"功能清单小节

## Workflow follow-up

- 实现完成并验收后，归档该变更（`/opsx:archive`），增量 spec 将同步到 `openspec/specs/wiki/*` 与 `openspec/specs/jira/collaboration`。
- 归档后更新 `README.md` 第五节目录结构中的 `wiki/` 描述（若 7.2 未覆盖）。
