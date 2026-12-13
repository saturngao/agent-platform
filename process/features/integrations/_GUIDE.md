# integrations

<!-- Part of agent-platform -->

## Scope

平台与外部系统的接入预留域：在菜单中预留链接入口，跳转外部前端项目；底层预留统一 API 与 MCP 接口供后续对接。当前只规划接口形态与菜单外链约定，不实现具体外部系统适配；全仓 grep `mcp` 无命中，`README.md:6` 有 ops-agent 通过 API 接入的意向。

## Key Source Files

尚无源码，待实现。可复用机制包括：

- `server/src/main/java/com/aip/platform/system/entity/Menu.java:38-39`：`isFrame` 取 0 表示外链、1 表示非外链。
- `web/src/layout/components/Sidebar/SidebarItem.vue:79`、`web/src/layout/components/AppLink.vue:24`：通过 `http(s):` 前缀识别外部链接。

## Related Context

- `process/context/planning/all-planning.md`：外部接入与菜单外链规划资料。
- `process/features/system-management/_GUIDE.md`：菜单外链的落点与权限边界。

## Current Status

Status: not-started

理由：当前仅约定接口形态与菜单外链机制，尚未实现具体适配。

## Folder Contents

```
process/features/integrations/
  active/       -- 进行中的计划（每个任务放在 `{slug}_{date}/` 任务目录中）
  completed/    -- 已归档的计划
  backlog/      -- 延后或待启动的计划
```

计划、规格、报告与参考材料统一放在每个 `{slug}_{date}/` 任务目录内；不要创建同级的 `reports/` 或 `references/` 目录。
