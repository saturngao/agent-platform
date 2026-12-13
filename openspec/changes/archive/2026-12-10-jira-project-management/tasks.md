# Tasks

## 1. 数据库与权限基线

- [x] 1.1 新增 `sql/project-management.sql`，用 `CREATE TABLE IF NOT EXISTS` 创建 `pm_project`（含 `issue_seq`）、`pm_project_member`、`pm_issue`、`pm_sprint`、`pm_issue_link`，并为 `(project_id, issue_no)`、`(from_issue_id, to_issue_id, link_type)` 建唯一约束；验证脚本在测试库连续执行两次无报错且表结构存在
- [x] 1.2 在同一脚本中写入菜单目录 800、页面菜单 801–805（`pm/project`、`pm/backlog`、`pm/board`、`pm/sprint` 对应真实 `web/src/views/pm/**/index.vue`）、按钮权限 8000 段与 `WHERE NOT EXISTS` 角色授权；验证重复执行后无重复菜单或角色授权
- [x] 1.3 记录手工迁移与回滚步骤（drop `pm_*`、删除 800/8000 段菜单及 `sys_role_menu`），验证回滚步骤不触碰 `work_*` 表

## 2. 后端项目与成员

- [x] 2.1 先写 `ProjectServiceImplTest`：覆盖创建项目、项目列表按成员过滤、非成员不可见、无权限写操作被拒绝；运行 `cd server && mvn -Dtest=ProjectServiceImplTest test` 确认失败后再实现
- [x] 2.2 新增 `com.aip.platform.pm` 的 `entity` / `dto` / `mapper` / `service` / `service/impl` 项目与成员代码，显式声明审计字段和 `del_flag`，不继承 `BaseEntity`，不复用 `work_task`；运行 2.1 的测试直到全绿
- [x] 2.3 新增 `ProjectController` 的 `/api/pm/project` 查询、创建、更新与成员维护接口，写接口加 `@PreAuthorize("@permissionChecker.has('pm:project:add')")` 等权限码；验证 `mvn -Dtest=ProjectControllerTest test` 全绿且接口路径与权限码符合 design.md

## 3. 后端议题层级与类型

- [x] 3.1 先写 `IssueKeyGeneratorTest` 与 `IssueHierarchyValidatorTest`：覆盖项目标识格式、编号递增、STORY 必须有 EPIC 父级、TASK 必须有 STORY 父级、BUG 严重级别必填；运行对应 `mvn -Dtest=IssueKeyGeneratorTest,IssueHierarchyValidatorTest test` 确认失败
- [x] 3.2 实现议题实体、DTO、Mapper 与 `IssueServiceImpl`，以项目计数器事务生成 `<PROJECT_KEY>-<N>` 并保证唯一；运行 3.1 测试直到全绿
- [x] 3.3 新增 `IssueQueryFilterTest` 与议题查询实现，覆盖项目、类型、状态、负责人、Sprint 组合过滤以及缺陷类型筛选；运行 `mvn -Dtest=IssueQueryFilterTest test` 全绿
- [x] 3.4 新增 `IssueController` 的创建、详情、列表与更新接口；验证 `mvn -Dtest=IssueControllerTest test` 全绿，且 `work_task` / `work_log` 数据与接口未被修改

## 4. 后端 Sprint、Backlog、看板与关联

- [x] 4.1 先写 `SprintCompletionPolicyTest`：覆盖 PLANNED/ACTIVE/COMPLETED 流转、结束日期早于开始日期被拒绝、完成 Sprint 后未完成议题回到 Backlog 且状态不变；运行 `mvn -Dtest=SprintCompletionPolicyTest test` 确认失败
- [x] 4.2 实现 `pm_sprint` 实体、DTO、Mapper、Service 与 `/api/pm/sprint` 接口，加入事务；运行 4.1 测试直到全绿
- [x] 4.3 先写 `BacklogOrderApplierTest`，覆盖有序 ID 重排、跨项目 ID 拒绝、排序不改变父子与关联；运行 `mvn -Dtest=BacklogOrderApplierTest test` 确认失败后实现并重跑至全绿
- [x] 4.4 先写 `BoardStatusTransitionTest`，覆盖 TODO/IN_PROGRESS/IN_REVIEW/DONE 移动与非法状态拒绝；实现看板移动接口后运行 `mvn -Dtest=BoardStatusTransitionTest test` 全绿
- [x] 4.5 先写 `IssueLinkCycleDetectorTest`：覆盖 relates、duplicates、blocks、自关联、重复关联和 blocks 闭环；实现 `pm_issue_link` 写入校验与查询后运行 `mvn -Dtest=IssueLinkCycleDetectorTest test` 全绿

## 5. 前端页面与 API

- [x] 5.1 先写 `web/src/api/pm.test.js`，覆盖项目列表、议题查询、Backlog 重排、看板移动、Sprint 完成、关联创建的参数映射；运行 `cd web && npm test -- src/api/pm.test.js` 确认失败后再实现
- [x] 5.2 实现 `web/src/api/pm.js`，`baseURL` 沿用现有 `/api` 约定；运行 5.1 测试直到全绿
- [x] 5.3 先写 `web/src/views/pm/board/boardState.test.js`，覆盖四列状态流转和非法列拒绝；运行 `npm test -- src/views/pm/board/boardState.test.js` 确认失败后实现看板状态逻辑并重跑至全绿
- [x] 5.4 实现 `web/src/views/pm/project/index.vue`、`backlog/index.vue`、`board/index.vue`、`sprint/index.vue` 与议题详情抽屉组件；运行 `npm test` 与 `npm run build` 全绿
- [x] 5.5 核对 `sql/project-management.sql` 中 801–805 菜单的 `component` 与 `web/src/views/pm/**/index.vue` 一一对应；验证登录后 `/pm/project`、`/pm/backlog`、`/pm/board`、`/pm/sprint` 均能打开且不出现 404

## 6. 集成验证与收尾

- [x] 6.1 在 `server/` 执行 `mvn test`、在 `web/` 执行 `npm test`，验证两端全部测试通过且进程正常退出
- [x] 6.2 在无数据库、无模型端点、无 SMTP 条件下复跑：`cd server && mvn -o test` 与 `cd web && npm test`，验证首批测试无需外部服务；扫描测试源码确认无 `@SpringBootTest`、HTTP 客户端、`DataSource`、`ProcessBuilder` 或真实网络调用
- [x] 6.3 手工冒烟：创建项目 → 创建 EPIC/STORY/TASK/BUG → 加入 Sprint → 看板移动 → 创建 blocks 关联 → 完成 Sprint；验证 `work_task` / `work_log` / `work_summary` 数据未改变，且 `pm_issue_link` 未产生环
- [x] 6.4 更新 `process/context/database/all-database.md`、`process/context/uxui/all-uxui.md` 与 `process/features/project-management/_GUIDE.md`，记录 `pm_*` 表、`/pm` 页面与模块状态；运行上下文发现校验并确认 0 warnings / 0 failures
- [x] 6.5 运行 `openspec-cn validate jira-project-management`，验证变更制品结构通过校验

## Workflow follow-up

- 审查通过后归档该变更，并将 `project-management` 能力合并进主 specs。
- 后续单独开变更处理评论、附件、通知、自定义字段与跨项目关联。
