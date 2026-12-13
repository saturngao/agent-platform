# project-management

<!-- Part of agent-platform -->

## Scope

类 JIRA 的研发项目管理域，规划 Epic、Story、Task 三级拆解、Sprint 迭代规划与看板视图，并区分缺陷（Bug）与需求（Story）、支持议题关联。该域独立于现有 `work-management`：不复用 `work_task`、`work_log` 的数据表、接口或前端页面，避免把个人工作记录与研发议题管理混在一起。

## Key Source Files

- `openspec/changes/jira-project-management/`：当前变更的 proposal/spec/design/tasks。
- `sql/project-management.sql`：`pm_project`、`pm_project_member`、`pm_issue`、`pm_sprint`、`pm_issue_link` 五表，800/8000 段菜单与角色授权；手工幂等执行，回滚脚本在注释中。
- `server/src/main/java/com/aip/platform/pm/`：`entity` / `dto` / `mapper` / `service` / `service/impl` / `controller` / `util`；项目、议题、Sprint、Backlog、看板状态与关联闭环逻辑。
- `server/src/test/java/com/aip/platform/pm/`：JUnit 5 + Mockito 测试；不启动 Spring 上下文，不依赖数据库、模型端点或 SMTP。
- `web/src/api/pm.js`、`web/src/views/pm/**`：`/api/pm/**` 请求封装、5 个动态路由页面与议题详情抽屉；Vitest 覆盖 API 参数映射与看板状态逻辑。

## Related Context

- `process/context/planning/all-planning.md`：研发议题与迭代规划资料。
- `process/context/tests/all-tests.md`：后续实现需补齐的测试入口。
- `process/features/work-management/_GUIDE.md`：边界声明，明确不复用 `WorkTask`。

## Current Status

Status: in-progress

理由：`jira-project-management` 变更正在 apply；数据库、后端议题/Sprint/Backlog/看板/关联与前端页面/API 已实现并通过单元测试与构建，等待 OpenSpec 变更校验和归档。

## Folder Contents

```
process/features/project-management/
  active/       -- 进行中的计划（每个任务放在 `{slug}_{date}/` 任务目录中）
  completed/    -- 已归档的计划
  backlog/      -- 延后或待启动的计划
```

计划、规格、报告与参考材料统一放在每个 `{slug}_{date}/` 任务目录内；不要创建同级的 `reports/` 或 `references/` 目录。
