# Proposal

## Why

平台的「工作管理」模块只有一张轻量任务表（状态、优先级、负责人、截止日期），无法承载真实研发或项目协作所需的项目维度、需求层级（Epic/故事/子任务）、Sprint 规划、看板流转、评论与附件、工时统计和过程度量。用户需要一个功能对标 JIRA 的项目管理模块，在本平台内对软件开发及其他项目的全流程进行统一管理，并与平台已有的 RBAC、大模型、工作流引擎、工作日志与 AI 总结能力形成协同。

## What Changes

- 新增独立后端模块 `server/src/main/java/com/aip/platform/jira/`（entity/vo/mapper/service/controller 分层，遵循项目既有范式）与前端页面 `web/src/views/jira/`、接口层 `web/src/api/jira.js`。
- 新增 `jira_*` 系列数据表与独立建表脚本 `sql/jira-module.sql`（含目录/菜单/按钮权限与角色授权，幂等可重复执行）。
- 新增项目管理域能力：项目、成员角色、Issue 类型/状态、Epic、子任务、标签、组件、富文本描述、Issue 关联、批量操作。
- 新增自定义字段能力：文本/数字/日期/单选/多选/人员六类字段，按 Issue 类型绑定，支持必填、默认值、表单渲染与筛选。
- 新增搜索能力：JQL 风格查询语言、排序、保存并共享的筛选器、快速搜索。
- 新增敏捷规划能力：Backlog 排序、Sprint 规划与关闭、Scrum/Kanban 看板（泳道、快速筛选、每列数量上限）、原生 HTML5 卡片拖拽、Epic 面板。
- 新增版本与路线图能力：版本管理、发布说明、路线图与甘特式时间线。
- 新增工作流与自动化能力：转迁规则（校验条件、需填字段、角色约束）、转迁触发 `WorkflowEngine`（异步、`bizNo` 关联 Issue）、自动化规则、webhook、完整变更历史。
- 新增协作能力：评论与 @提及、附件、关注者、站内通知与邮件通知。
- 新增工时能力：预估/登记/剩余工时、工时报表，并单向同步到 `work_log` 供现有 AI 总结消费。
- 新增报表能力：仪表盘、燃尽图、速度图、累计流图、导入与导出。
- 新增 AI 辅助能力：Issue 分类与优先级建议、疑似重复检测、Sprint 与发布摘要、评论摘要（复用 `LlmClient`）。
- **不修改**现有 `work` 模块的表结构、接口与页面语义；不做实时协同推送（无 WebSocket）；不接入钉钉/Slack 等外部平台（外部集成仅提供 webhook）；不提供 Jira Service Management 类服务台。无破坏性变更。

## Capabilities

### New Capabilities

- `jira/project-and-issues`: 项目与项目模板、项目成员角色、Issue 类型/状态、Epic、子任务、标签、组件、富文本描述、Issue 间关联（阻塞/重复/关联）、批量操作与项目级数据权限
- `jira/custom-fields`: 六类自定义字段的定义、按 Issue 类型绑定、必填与默认值、表单与筛选消费
- `jira/search-and-filters`: JQL 风格查询语言、排序、保存与共享筛选器、快速搜索
- `jira/agile-planning`: Backlog 排序、Sprint 规划与关闭、Scrum/Kanban 看板（泳道/快速筛选/每列数量上限）、卡片拖拽、Epic 面板
- `jira/releases-roadmap`: 版本与发布管理、发布说明、路线图与甘特式时间线
- `jira/workflow-automation`: 状态转迁规则、转迁触发工作流引擎、自动化规则、webhook、完整变更历史
- `jira/collaboration`: 评论与 @提及、附件、关注者、站内通知与邮件通知
- `jira/time-tracking`: 预估工时与登记工时、剩余工时、工时报表、与 `work_log` 的单向同步
- `jira/reporting`: 项目仪表盘、燃尽图、速度图、累计流图、导入与导出
- `jira/ai-assistance`: Issue 分类与优先级建议、疑似重复检测、Sprint/发布摘要、评论摘要
- `jira/work-integration`: Issue 关联 `work_task`、工时同步 `work_log`、与 AI 总结衔接、菜单与按钮权限接入约定

### Modified Capabilities

（无——`openspec/specs/` 当前为空，无既有能力被修改。）

## Impact

- **数据库**：新增 `jira_*` 表（项目、Issue、Epic、Sprint、看板、评论、附件、工时、变更历史、转迁规则、自定义字段、通知、关注者、webhook 等）；`sys_menu`/`sys_role_menu` 新增 JIRA 目录（800）、菜单（8000-8009）与按钮（80100 起，权限标识 `jira:<对象>:<动作>`）。不改动既有表。
- **后端**：新增 `com.aip.platform.jira` 包；复用 `R/PageResult/PageParam/BusinessException/SecurityUtils/PermissionChecker`、`WorkTask` 关联、`WorkflowEngine.runAsync`、`MailService`、`LlmClient`、`/uploads/**` 静态映射与 `KnowledgeFileStore` 的文件存储写法。接口前缀 `/api/jira/**`。
- **前端**：新增 `web/src/views/jira/` 页面与 `web/src/api/jira.js`；图表复用 ECharts，富文本复用 markdown-it，看板拖拽用原生 HTML5（同 `workflow/designer`），不新增 npm 依赖。
- **SQL 执行注意**：`sql/init-permissions.sql` 重跑会删除 `menu_id >= 1000` 的菜单与授权（含 skill/knowledge/jira 的按钮），重跑后需再执行 `sql/jira-module.sql` 恢复 JIRA 权限。
- **角色**：不新增系统角色；JIRA 权限默认仅超管拥有，部门主管/普通员工由管理员在角色管理中按需分配。
- **测试**：项目当前无测试基座；仅对 JQL 解析、转迁规则等纯逻辑补少量单元测试，其余以人工验收为准。
