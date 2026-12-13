# Design

## Context

参见 `proposal.md` 的 Why，行为契约见 `specs/project-management/spec.md`。现状约束：现有 `work_task` / `work_log` 是不继承 `BaseEntity` 的单表 CRUD，没有项目、Sprint、议题层级或成员表；`process/features/project-management/_GUIDE.md:7` 明确要求不复用这些表、接口和页面。仓库没有 Flyway/Liquibase，菜单与按钮权限都由 `sys_menu` 驱动，前端路由由 `/api/auth/routers` 动态下发；没有 OpenAPI，接口契约只能在变更制品内描述。

## Goals / Non-Goals

**Goals:**

- 建立与现有工作管理隔离的 `pm` 后端业务域和 `pm_*` 数据模型。
- 用可单测的纯逻辑承载议题编号、Backlog 排序、Sprint 完成策略和关联环路校验。
- 前端以动态菜单路由暴露项目、Backlog、看板、Sprint 页面；无静态路由改动。
- 所有新规则按 TDD 补测试，后端不启动 Spring 上下文，前端不引入 E2E。

**Non-Goals:**

- 不迁移或改写 `work_task` / `work_log` / `work_summary` 数据。
- 不实现评论、附件、工时、通知、自定义字段、外部项目集成。
- 不引入数据库测试框架、Flyway、Liquibase 或 CI。
- 不新增前端按钮级权限指令；按钮显隐不能替代后端鉴权。

## Decisions

### 1. 独立 `pm` 业务域与 `pm_*` 表，不复用 `work`

采用 `com.aip.platform.pm` 包和 `pm_project` / `pm_project_member` / `pm_issue` / `pm_sprint` / `pm_issue_link` 五张表。现有 `work_task` 的 `parent_id` 只是默认 0，没有树查询；其“负责人或本部门”数据范围也不适用于项目成员模型。复用会让 Epic/Story/Task 层级、Sprint 和成员权限都变成对现有表的破坏性扩展。

备选方案：扩展 `work_task` 并增加新列。放弃原因是会改变既有 API 语义和 `work-management` 基线，且现有表缺少 `remark` / `params` 列，继承 `BaseEntity` 会直接踩坑。

### 2. 显式审计字段，不继承 `BaseEntity`

五张新表显式声明 `create_by` / `create_time` / `update_by` / `update_time` / `del_flag TINYINT DEFAULT 0`，按 MySQL 5.7+ / MariaDB 10.6+ 语法兼容。`BaseEntity` 含 `remark` / `params`，而本次模型不需要这些列；`WorkTask.java:19-26` 已记录过继承后出现不存在列的实际问题。

备选方案：给所有新表补 `remark` / `params` 后继承 `BaseEntity`。放弃原因是会为不需要的字段增加存储和接口负担。

### 3. 后端沿用现有轻量分层，但新增 DTO

后端按 `entity` / `dto` / `mapper` / `service` / `service/impl` / `controller` 组织。`IProjectService` / `IIssueService` / `ISprintService` / `IIssueLinkService` 不继承 MyBatis-Plus `IService`，实现继承 `ServiceImpl`，复杂 SQL 用 `@Select("<script>")` 字符串常量。写入使用 `@Transactional(rollbackFor = Exception.class)`，校验失败抛 `BusinessException` 由 `GlobalExceptionHandler` 转 `R.fail`。

独立于 `work` 域新增 `dto`，是因为议题创建、看板移动、Backlog 重排、关联创建的入参形状不同，且需要表达层级、严重级别和关联类型约束；继续用 entity 当请求体会把校验逻辑污染到持久化对象。

备选方案：完全复制 `work` 域的无 DTO 写法。放弃原因是新域有更多组合校验和状态流转，单靠 entity 难以保持边界清晰。

### 4. 议题编号由项目计数器生成

`pm_project` 增加 `issue_seq` 计数器；创建议题时在同一事务内先 `UPDATE pm_project SET issue_seq = issue_seq + 1`，再用新值生成 `<PROJECT_KEY>-<N>`，并对 `(project_id, issue_no)` 加唯一约束。这样无需数据库 sequence，也符合 MySQL 5.7 语法。

备选方案：查询当前最大编号后加一。放弃原因是并发创建会产生重复编号。

### 5. Backlog 排序与 Sprint 完成策略做成纯逻辑

`backlog_order` 用整数持久化；重排接口一次性接收有序议题 ID，在事务内校验 ID 全属于同一项目后写回。Sprint 状态为 `PLANNED` / `ACTIVE` / `COMPLETED`；完成时把未完成的议题 `sprint_id` 清空，使其回到 Backlog，但保留原状态。编号生成、排序校验和 Sprint 完成策略抽成可直接 `new` 的纯逻辑组件，便于 JUnit 5 覆盖边界，不需要 H2 或 `@SpringBootTest`。

### 6. blocks 关联闭环在写入前校验

`pm_issue_link` 记录 `from_issue_id` / `to_issue_id` / `link_type`，唯一约束覆盖三者。创建 `blocks` 关联前，以 `from → to` 为方向在现有图中做深度优先搜索；若目标已能到达来源，则拒绝并提示循环依赖。自关联和重复关联在更早的入参校验阶段拒绝。

备选方案：仅在查询时忽略环。放弃原因是会把脏数据留到运行期，且看板展示会出现不可解释的阻塞关系。

### 7. 项目成员决定数据范围，写操作叠加 `pm:*` 权限码

查询接口按当前用户的项目成员关系过滤；非成员看不到项目及其议题。写接口在 `@PreAuthorize("@permissionChecker.has('pm:...')")` 之外，再由 service 校验当前用户是否为项目 `OWNER` / `ADMIN` / `MEMBER` 且具备相应操作权限。超管通过现有 `permissionChecker` 放行权限码，但数据范围仍需显式处理。

备选方案：照搬 `work` 的“负责人或本部门”过滤。放弃原因是项目协作不按部门边界组织，且会错误放开同部门非成员。

### 8. 手工幂等 SQL，菜单 ID 使用 800 / 8000 段

新增 `sql/project-management.sql`：用 `CREATE TABLE IF NOT EXISTS` 建表；先 `DELETE FROM sys_menu WHERE menu_id BETWEEN 8000 AND 8099` 再插入按钮权限，避免重复执行重复授权；角色授权用 `INSERT ... SELECT ... WHERE NOT EXISTS`。菜单目录 ID 800，菜单 ID 801–805，按钮 ID 8000 起。前端 `component` 字符串必须命中 `src/views/pm/**/index.vue`，否则动态路由会静默回落 404。

备选方案：修改 `sql/schema.sql`。放弃原因是该文件是破坏性全量重建脚本，不适合增量上线。

### 9. 前端只用动态菜单，不新增静态路由

新增 `web/src/api/pm.js` 与 `web/src/views/pm/project/index.vue`、`backlog/index.vue`、`board/index.vue`、`sprint/index.vue`；议题详情做成 board/backlog 内复用的抽屉组件，不单独注册菜单。菜单由 SQL 脚本写入 `sys_menu`，页面路径沿用现有 `域/页面/index` 约定。前端 Vitest 覆盖 API 参数映射与看板状态流转；不引入浏览器测试。

备选方案：在 `web/src/router/index.js` 增加静态路由。放弃原因是会与 `sys_menu` 动态路由重复，且绕过权限菜单控制。

## Risks / Trade-offs

- **[风险] 无 Flyway，SQL 靠手工执行** → 脚本必须可重复执行；迁移步骤和回滚步骤写进本设计，执行后核对 `sys_menu` 与角色授权。
- **[风险] 菜单/按钮 ID 与既有数据冲突** → 已确认 800 / 8000 段未被占用；脚本仍限定 ID 范围删除再插入。
- **[风险] 无数据库自动化测试** → 编号、排序、Sprint 完成、关联环路校验抽为纯逻辑单测；SQL 的正确性通过手工迁移核对，不作为自动化 gate。
- **[风险] 项目成员权限与现有 `data_scope` 不同** → 新域独立实现，不修改 `identity-access-control` 或超管判定。
- **[风险] 动态路由 component 写错会静默 404** → 菜单字符串与真实文件一一对应，并在完成时人工核对 `/pm/*` 路由。
- **[权衡] 不在本次范围的功能较多** → 先把议题、Sprint、看板、关联跑通；评论、附件、通知等留后续变更。

## Migration Plan

1. 备份现有数据库。
2. 手工执行 `sql/project-management.sql`，确认 `pm_*` 表和 800 / 8000 段菜单、权限、角色授权写入成功。
3. 部署后端与前端；登录后确认 `/pm/project`、`/pm/backlog`、`/pm/board`、`/pm/sprint` 菜单可见且能打开。
4. 冒烟验证：创建项目 → 创建 EPIC/STORY/TASK → 加入 Sprint → 看板移动 → 创建关联 → 完成 Sprint。
5. 回滚：下线新前后端代码；`DROP TABLE IF EXISTS pm_*`；删除 `sys_menu` 中 800 / 8000 段及其 `sys_role_menu` 关联。回滚不影响 `work_*` 数据。

## Open Questions

- 后续是否需要议题活动历史与评论，本变更不引入。
- 后续是否需要自定义字段和跨项目关联，本变更的 `pm_issue_link` 仅限项目内关联。
