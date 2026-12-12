# Design — add-jira-project-management

## Context

平台后端为 Spring Boot 3.2.5 单体（`com.aip.platform`），模块分层 `entity / vo或dto / mapper（@Select 内联 SQL，无 XML）/ service / controller`；统一响应 `R`、分页 `PageResult/PageParam`、异常 `BusinessException + GlobalExceptionHandler`；鉴权 `PermissionChecker + @PreAuthorize`；数据权限靠 Mapper 内联 SQL 三参数（isAdmin/userId/deptId）过滤。前端 Vue3 + Element Plus，页面由 `sys_menu` 动态注入路由，api 层为 `http.get/post/put/del` 封装。动机见 proposal.md - Why，行为需求见 `specs/jira/*/spec.md`。

与本设计强相关的现状约束：

- 审计自动填充：`MybatisPlusConfig#metaObjectHandler` 用 `strictInsertFill`，但全工程无 `@TableField(fill=...)`，推断当前不生效（时间靠 DDL 默认值，create_by 可能为空）。JIRA 新实体将显式加 `fill` 注解并在第一批任务中用用例验证。
- 菜单 ID 已占用：目录 1-5、600（技能库）、700（知识库）；`init-permissions.sql` 重跑会删除 `menu_id >= 1000` 的菜单与授权。
- `WorkflowEngine.runAsync` 已存在（`CompletableFuture.supplyAsync`），`WfInstance.bizNo` 为字符串业务单号。
- 无 WebSocket、无测试基座、无拖拽库（designer 用原生 HTML5 拖拽）。

## Goals / Non-Goals

**Goals**

- 一个可独立演进、对 `work` 模块零侵入的 `jira` 业务包与 `jira_*` 表族。
- 全部外部行为满足 11 个增量 spec；第一阶段（项目/Issue/权限/列表详情）完成后模块即可用。
- 复用平台既有基础设施，不新增后端与前端依赖。

**Non-Goals**

- 不做实时协同（WebSocket）、不做服务台、不做外部 IM 集成（仅 webhook）。
- 不迁移或替换 work_task/work_log 既有数据与页面。
- 不引入搜索引擎（ES）与消息队列；检索与异步均以 MySQL + 线程池实现，规模以单团队~万级 Issue 为设计上限。

## Decisions

### D1 模块边界与包结构

新增 `server/src/main/java/com/aip/platform/jira/`，子包按领域而非按层再切分：

```
jira/
├── entity/          全部 @TableName("jira_*") 实体
├── vo/              查询/提交 VO（含 IssueQuery、BoardQuery 等）
├── mapper/          BaseMapper + @Select 内联动态 SQL（遵循项目无 XML 约定）
├── service/ + impl/ 领域服务接口与实现
├── controller/      /api/jira/** REST
├── jql/             JQL 词法/语法解析 → AST → 受控 SQL 条件
├── board/           看板列/泳道/rank 聚合服务
├── automation/      转迁规则引擎、自动化规则执行器、webhook 推送
├── notify/          通知生成、去重聚合、邮件下行（委托 work.mail.MailService）
├── ai/              AI 辅助（委托 llm.client.LlmClient，日志走 llm_call_log）
└── file/            附件存储（参照 knowledge/file/KnowledgeFileStore 范式）
```

理由：与既有模块（skill 有 `file/script`、workflow 有 `engine`）的"领域子包"实践一致。
备选：按层平铺（controller 全放一层）——被否，JIRA 领域过大，平铺会形成数百行的大文件堆。

### D2 数据模型（表清单）

全部表：`jira_` 前缀、主键 `<实体>_id BIGINT AUTO_INCREMENT`、无物理外键、`del_flag TINYINT 0/2`（逻辑删除，与全局配置一致）、审计四列 + `remark` 齐全（实体继承 `BaseEntity`，与列严格对齐，避免 `fix-audit-columns` 类事故）。

| 表 | 关键列（除审计/del_flag 外） |
|---|---|
| `jira_project` | project_key(uk), name, type, description, owner_id, status(ENABLED/ARCHIVED), issue_seq(当前编号序号), template_id |
| `jira_project_member` | project_id, user_id, role(ADMIN/MEMBER/GUEST), uk(project_id,user_id) |
| `jira_issue_type` | project_id, name, icon, color, enable_subtask, enabled |
| `jira_status` | project_id, name, category(TODO/DOING/DONE), sort |
| `jira_transition` | project_id, from_status_id, to_status_id, name, allowed_roles, condition_expr, required_fields(JSON), workflow_def_id(可空), sort |
| `jira_issue` | issue_no(uk, "KEY-n"), project_id, issue_type_id, status_id, title, description(MEDIUMTEXT), epic_id, parent_id, assignee_id, assignee_name(冗余), reporter_id, priority, label_ids(逗号), component_id, sprint_id, fix_version_ids/affected_version_ids(逗号), estimate_hours, remaining_hours, start_date, due_date, backlog_rank(DOUBLE), sprint_rank(DOUBLE), work_task_id(桥接，可空) |
| `jira_epic` | project_id, name, color, status, done |
| `jira_issue_link` | from_issue_id, to_issue_id, link_type(BLOCKS/DUPLICATES/RELATES) |
| `jira_label` | project_id, name, color, uk(project_id,name) |
| `jira_component` | project_id, name, description, default_assignee_id |
| `jira_field` | field_key(uk), name, field_type(TEXT/NUMBER/DATE/SELECT/MULTI_SELECT/USER), description, enabled |
| `jira_field_option` | field_id, value, sort, project_id(可空=全局选项) |
| `jira_field_binding` | field_id, project_id, issue_type_id, required, default_value |
| `jira_field_value` | issue_id, field_id, val_text, val_num, val_date, val_user_id, val_option_ids(逗号); idx(issue_id), idx(field_id,val_num), idx(field_id,val_date) |
| `jira_filter` | name, jql, shared(0/1), create_by |
| `jira_sprint` | project_id, name, goal, start_date, end_date, status(PLANNED/ACTIVE/CLOSED), closed_at, summary_md(总结) |
| `jira_board` | project_id, name, type(SCRUM/KANBAN), swimlane(NONE/ASSIGNEE/EPIC/PRIORITY/TYPE) |
| `jira_board_column` | board_id, status_id, name, wip_limit, sort |
| `jira_comment` | issue_id, content(MEDIUMTEXT), mentions(逗号 user_id), edited_flag |
| `jira_attachment` | issue_id, file_name, store_path, size, content_type, upload_by |
| `jira_worklog` | issue_id, work_date, hours_spent DECIMAL(6,1), note, remaining_after, synced_work_log_id(可空), sync_flag |
| `jira_watcher` | issue_id, user_id, uk(issue_id,user_id) |
| `jira_notification` | user_id, event_type, title, content, issue_no, batch_ids(TEXT), read_flag, created_at; idx(user_id,read_flag) |
| `jira_change_history` | issue_id, field_name, old_value, new_value, operator, source(LIST/BOARD/BULK/AUTOMATION/IMPORT), created_at; idx(issue_id) |
| `jira_automation_rule` | project_id, name, trigger(CREATED/TRANSITIONED/ASSIGNED/COMMENTED), condition(JSON), action(JSON), enabled |
| `jira_version` | project_id, name, release_date, description, status(UNRELEASED/RELEASED/ARCHIVED), released_at, notes_md |
| `jira_webhook` | project_id, url, secret, events(逗号), enabled |
| `jira_webhook_log` | webhook_id, event, payload(摘要), status, retry_count, last_error, created_at |

状态/看板/Sprint 统计类数据一律实时查询聚合，不落中间表（规模可控，避免同步复杂度）。

### D3 Issue 编号生成

并发下必须唯一连续：转迁用 `UPDATE jira_project SET issue_seq = issue_seq + 1 WHERE project_id = ?` 的原子自增，取回值拼 `KEY-n` 后插入（同事务）。
备选：独立 `jira_seq` 表（等价）、`MAX(issue_no)+1`（并发下会重号，否决）、UUID（不可读，否决）。

### D4 排序 rank 策略

`backlog_rank`/`sprint_rank` 用 DOUBLE 中值插入（放到两张卡片之间取 `(a+b)/2`）；检测到相邻差值 < 1e-6 时对该 Sprint/Backlog 整段重整为 1000 间隔。
备选：LexoRank 字符串（JIRA 原版做法，抗碎片更好但实现复杂）——当前规模（单列数百卡）浮点足够，留有重整兜底。

### D5 状态机两层设计

- 第一层（事实状态）：`jira_issue.status_id` + `jira_transition` 规则表，服务内校验（角色、条件、必填），失败拒绝转迁并回滚看板位置。
- 第二层（流程编排）：`jira_transition.workflow_def_id` 非空时，转迁成功后调用 `WorkflowEngine.runAsync(definition, params)`，`bizNo = "JIRA-ISSUE-" + issueId`；实例失败仅记通知，不影响已完成的转迁。

理由：现有 `WorkflowEngine` 是"一次跑完的 DAG"，不是常驻等待人工节点的状态机，直接拿它管理 Issue 状态会导致每次状态查询都依赖流程实例，复杂且脆弱；两层设计让看板拖拽保持即时反馈，复杂审批/LLM 流程异步旁挂。
备选：全量交给工作流引擎管理状态（否决，理由如上）；纯规则表不接引擎（用户明确要求引擎集成，否决）。

### D6 JQL 解析与防注入

手写 tokenizer（引号字符串、数字、标识符、运算符）+ 递归下降 parser 产出 AST；字段名走白名单（内置字段 + 启用中的 `jira_field.field_key`）；AST 只翻译为参数化的 QueryWrapper 条件或固定列名 SQL 片段，用户输入永不拼接进 SQL。语法错误返回 400 并带错误片段位置。
备选：引入 ANTLR（新依赖，否决）；正则粗解（无法处理括号嵌套，否决）。

### D7 自定义字段值存储：行式 EAV

`jira_field_value` 按 (issue_id, field_id) 一行存类型化列（val_text/val_num/val_date/val_user_id/val_option_ids），查询字段加索引。
备选：Issue 表加 JSON 列（MariaDB 10.6+ 支持）——筛选需 JSON 函数，索引与统计复杂且与现有"列式 + 内联 SQL"风格割裂，否决；每字段一张表（表爆炸，否决）。

### D8 工时与 work 桥接（单向）

`jira_worklog` 登记成功且系统参数 `jira.worklog.sync` 开启时，进程内调用既有 `IWorkLogService` 落一条日志（workDate=登记日期、hoursSpent=耗时、content 含 Issue 编号、userId=登记人、taskId=Issue 桥接的 work_task_id 可空），回写 `synced_work_log_id`；修改/删除登记不反向改日志（新登记补差额）。关闭期间产生的登记不回补。
理由：满足"AI 总结纳入 JIRA 工时"且不碰 work 代码；反向同步需双写一致性与冲突合并，超出必要复杂度。

### D9 附件存储

文件落 `platform.upload.path`（./uploads）下 `jira/{projectId}/{issueId}/{uuid}.{ext}`，DB 存元数据；存储名服务端生成（防目录穿越/重名），原文件名仅在元数据中保留；下载走既有 `/uploads/**` 静态映射（受登录态由前端 api 触发下载），超限校验复用全局 multipart 配置。参照 `KnowledgeFileStore`。

### D10 通知：站内表 + 聚合去重 + 邮件复用

事件发生 → `notify` 服务计算接收人（关注者 + 直接相关人）→ 写 `jira_notification`（同一用户同一批量事件聚合一条，batch_ids 存编号列表）→ 按个人偏好决定是否委托 `MailService` 发邮件（失败仅记日志）。未读数由前端轮询 `/api/jira/notification/unread-count`（60s 间隔）。
备选：SSE 推送（平台有 WebFlux 但无全局推送通道，引入跨模块基建，超出 Non-Goals，否决）。

### D11 前端结构

```
web/src/
├── api/jira.js                       # 全部 JIRA 接口（http.get/post/put/del）
└── views/jira/
    ├── project/index.vue             # 项目管理（列表+弹窗）
    ├── issue/list/index.vue          # Issue 列表（搜索/批量）
    ├── issue/detail/index.vue        # Issue 详情（隐藏路由 /jira/issue/detail/:issueId）
    ├── board/index.vue               # 看板（列/泳道/拖拽/快速筛选）
    ├── backlog/index.vue             # Backlog + Sprint 规划
    ├── epic/index.vue                # Epic 面板
    ├── release/index.vue             # 版本管理 + 发布说明
    ├── roadmap/index.vue             # 路线图时间线（ECharts 自绘 or CSS 条带）
    ├── report/index.vue              # 仪表盘/燃尽/速度/累计流（ECharts）
    ├── worklog/index.vue             # 工时报表
    ├── notify/index.vue              # 站内通知
    └── setting/index.vue             # 字段/自动化/webhook/导入导出入口（项目管理员）
```

- 路由：目录 `/jira` + 上述菜单组件路径（`jira/xxx/index`），动态注入无需改 `router/index.js`；Issue 详情为静态隐藏路由（同 `workflow/designer` 模式，`activeMenu` 指向列表页）。
- 看板/Backlog 拖拽：原生 HTML5 dragstart/dragover/drop（复用 designer 的实现范式），不新增 npm 依赖。
- 富文本：详情描述与评论用已引入 markdown-it（html:false）渲染。
- 图表：ECharts 复用 dashboard 封装方式；时间线用 ECharts custom series 或 CSS grid 条带（实现期选一，行为以 spec 为准）。

### D12 权限与菜单 SQL

独立 `sql/jira-module.sql`，`skill-module.sql` 的幂等模式（先 DELETE 指定 ID 段再 INSERT）：

- 目录 `800`（/jira，icon Ticket）；菜单 `8000-8009`（项目、Issue、看板、Backlog、Epic、版本、报表、工时、通知、设置）；按钮 `80100` 起按 `<对象>:<动作>` 命名（`jira:project:add`、`jira:issue:add/edit/remove/import/export`、`jira:sprint:edit`、`jira:workflow:edit`、`jira:automation:edit`、`jira:webhook:edit`、`jira:filter:add/remove`、`jira:comment:add/edit/remove`、`jira:attachment:remove`、`jira:worklog:edit/remove`、`jira:field:add/edit/remove`、`jira:release:add/edit/remove`、`jira:ai:run` 等）。
- 授权：仅超管（role_id=1）自动获得；写入前用 SELECT 核对 ID 段未被占用。
- 建 DDL 与菜单分离为两个文件也可行，合并为单文件更便于一次执行；选择单文件 `sql/jira-module.sql`（DDL + 菜单 + 授权）。

### D13 审计字段填充

JIRA 实体统一继承 `BaseEntity`（表含全部审计列）并在 `createBy/createTime/updateBy/updateTime` 上加 `@TableField(fill = INSERT/INSERT_UPDATE)`，让既有 `metaObjectHandler` 真正生效；第一阶段先写一个插入用例验证 create_by 非空，若结论为 strict 填充与注解组合仍不生效，回退为 Service 层调用 `SecurityUtils.fillCreate/fillUpdate`（两方案任一生效即可，tasks 中有验证点）。

## Migration Plan

1. 执行 `sql/jira-module.sql`（建 `jira_*` 表 → 插菜单/按钮 → 授权超管）。幂等可重跑。
2. 部署包含 `jira` 包的新后端与前端（无既有表结构变更，无数据迁移）。
3. 回滚：下线新版本 + `DELETE FROM sys_role_menu WHERE menu_id BETWEEN 800 AND 80999; DELETE FROM sys_menu WHERE menu_id BETWEEN 800 AND 80999; DROP TABLE jira_*`（脚本附带回滚段注释）。既有模块不受影响。
4. 注意事项（写入 README）：`init-permissions.sql` 重跑会清掉 JIRA 按钮授权，需补跑 `jira-module.sql` 恢复。

## Risks / Trade-offs

- [EAV 字段值表在多字段筛选时自连接多] → 常用筛选字段建议加复合索引；单字段条件为主，组合场景用 EXISTS 子查询，规模可控。
- [浮点 rank 频繁拖拽后精度耗尽] → 间距阈值触发整段重整（D4）。
- [内联动态 SQL 越写越大（列表筛选+数据权限+JQL）] → JQL 翻译产物为受控条件片段，与权限过滤在 Service 层拼装；列表查询集中在少量 Mapper 方法。
- [异步工作流/自动化失败无感知] → 失败写通知与日志，运行实例可在工作流模块按 bizNo 追溯。
- [通知轮询的瞬时压力] → 未读计数接口走索引单表 COUNT，前端 60s 轮询，规模可控。
- [无测试基座导致回归风险] → 仅对 JQL parser、转迁规则校验、rank 计算、编号生成四类纯逻辑写 JUnit；其余以 spec 场景为人工验收清单。
- [大附件磁盘占用] → 上传限额沿用全局 60MB；实现期提供按项目的附件清理属于后续增强（不在本变更）。

## Open Questions

- 路线图时间线用 ECharts custom series 还是 CSS 条带实现——不影响外部行为与任务拆分，实现期决定。
- `jira.notification` 保留天数默认 90 天是否需要做成系统参数——实现期若成本低则顺手参数化，否则留默认值。
