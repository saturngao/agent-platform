# work-management

<!-- Part of agent-platform -->

## Scope

团队日常工作与管理报告模块：任务看板支持状态、优先级、进度、负责人与临期标红；工作日志支持按日期、任务、人员记录工时、成果、阻塞、下一步，并给出近 7 天统计。周报能力按本人、本部门或自选成员聚合日志，调用大模型生成五段式 Markdown 周报，并支持一键邮件推送。

## Key Source Files

- `server/src/main/java/com/aip/platform/work/controller/WorkTaskController.java`、`server/src/main/java/com/aip/platform/work/controller/WorkLogController.java`、`server/src/main/java/com/aip/platform/work/controller/SummaryController.java`。
- `server/src/main/java/com/aip/platform/work/service/`、`server/src/main/java/com/aip/platform/work/service/impl/`：`SummaryServiceImpl.java`（642 行）。
- `server/src/main/java/com/aip/platform/work/entity/`、`server/src/main/java/com/aip/platform/work/mapper/`、`server/src/main/java/com/aip/platform/work/vo/`：`WorkTask`、`WorkLog`、`WorkSummary`、`MailRequest`。
- `server/src/main/java/com/aip/platform/work/mail/MailService.java`。
- `server/src/main/java/com/aip/platform/work/util/MiniMarkdown.java`。
- `web/src/api/work.js`。
- `web/src/views/work/task/index.vue`、`web/src/views/work/log/index.vue`、`web/src/views/work/summary/index.vue`。

## Related Context

- `process/context/database/all-database.md`：任务、日志与周报表结构。
- `process/context/uxui/all-uxui.md`：看板、日志与周报界面约定。
- `process/context/tests/all-tests.md`：统计、聚合与周报生成测试。
- `process/features/system-management/_GUIDE.md`：日志可见范围与数据范围耦合。
- `process/features/llm-config/_GUIDE.md`：周报生成调用模型依赖。

## Current Status

Status: stable

理由：规格已固化全链路；首页示例数据、长链路不开事务、日志仅本人/本部门可见、邮件口令明文均属于显式 MVP 边界。

## Folder Contents

```
process/features/work-management/
  active/       -- 进行中的计划（每个任务放在 `{slug}_{date}/` 任务目录中）
  completed/    -- 已归档的计划
  backlog/      -- 延后或待启动的计划
```

计划、规格、报告与参考材料统一放在每个 `{slug}_{date}/` 任务目录内；不要创建同级的 `reports/` 或 `references/` 目录。
