# Proposal

## Why

现有 `work_task` / `work_log` 是面向个人工作记录的单表 CRUD：没有项目、Sprint、Epic/Story/Task 层级、缺陷与需求区分、议题关联或项目成员权限，无法支撑研发团队的项目管理。用户已明确需要一套独立于现有工作管理能力的类 JIRA 项目管理能力，并将该方向列入下一阶段改造。

## What Changes

- 新增 `project-management` 能力：支持项目、议题三级层级（Epic → Story → Task）、Sprint 迭代、Backlog、看板、缺陷/需求类型区分与议题关联。
- 新增独立数据模型：`pm_project`、`pm_issue`、`pm_sprint`、`pm_issue_link`、`pm_project_member`；不复用 `work_task`、`work_log`、`work_summary` 的表、接口或前端页面，也不迁移动既有数据。
- 后端新增 `com.aip.platform.pm` 业务域，沿用现有 `I*Service` / `ServiceImpl` / Mapper 注解 SQL / `R<T>` / `PageQuery` / `PageResult` / `@PreAuthorize` 模式；写操作按项目成员与权限码校验。
- 前端新增 `web/src/api/pm.js` 与 `web/src/views/pm/` 下的项目、Backlog、看板、Sprint、议题详情页面；页面通过 `sys_menu` 动态路由下发，不新增前端静态路由。
- 新增幂等 SQL 脚本 `sql/project-management.sql`：创建 `pm_*` 表、写入菜单与按钮权限、初始化角色授权；不修改破坏性的 `sql/schema.sql`。
- 所有实现任务按 TDD 执行：先补 JUnit 5 / Mockito 与 Vitest 测试，再实现生产代码；首批不改变现有自动化测试基线之外的验证方式。
- 不在本次范围：评论、附件、工时登记、自定义字段、通知、与外部项目集成、数据迁移、Docker、CI，以及现有 `work-management` 能力的任何行为变化。

## Capabilities

### New Capabilities

- `project-management`: 项目、Epic/Story/Task 议题层级、Sprint、Backlog、看板、缺陷/需求类型与议题关联的可验证系统行为。

### Modified Capabilities

无。

## Impact

- 后端新增业务域包 `server/src/main/java/com/aip/platform/pm/`，以及对应 JUnit 5 测试目录。
- 前端新增 `web/src/api/pm.js`、`web/src/views/pm/**/*.vue` 与对应 Vitest 测试。
- 数据库新增 `pm_*` 表与 `sql/project-management.sql` 手工迁移脚本；无 Flyway/Liquibase，需按现有约定手工执行。
- 菜单与权限新增 `pm:*` 权限码，沿用 `sys_menu` 的 `M/C/F` 行驱动动态路由与按钮权限；菜单/按钮 ID 使用未占用的 `800` / `8000` 段。
- API 前缀新增 `/api/pm/**`；鉴权沿用 Spring Security 登录态与方法级 `@PreAuthorize`，不修改登录/JWT 契约。
- 不改动 `work-management` 基线、`work_task` / `work_log` 数据、AI 总结与邮件推送链路。
