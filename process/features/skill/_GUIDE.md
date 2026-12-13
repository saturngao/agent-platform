# skill

<!-- Part of agent-platform -->

## Scope

技能是平台中可复用的领域方法：用 `SKILL.md` 正文定义能力说明，支持文件树增删改传、单技能/目录/ZIP 导入导出，并可绑定智能体或工作流，在执行前注入提示词。技能同时提供受控 Python 脚本工具调用，包含超时终止、输出截断与执行日志，是智能体工具循环的工作负载来源。

## Key Source Files

- `server/src/main/java/com/aip/platform/skill/controller/SkillController.java`（495 行）、`server/src/main/java/com/aip/platform/skill/controller/SkillScriptController.java`（221 行）。
- `server/src/main/java/com/aip/platform/skill/service/`、`server/src/main/java/com/aip/platform/skill/service/impl/`：`SkillScriptServiceImpl.java`（629 行）、`SkillImportServiceImpl.java`（484 行）。
- `server/src/main/java/com/aip/platform/skill/entity/`、`server/src/main/java/com/aip/platform/skill/mapper/`：`Skill`、`SkillBinding`、`SkillScript`、`SkillScriptLog`。
- `server/src/main/java/com/aip/platform/skill/file/SkillFileService.java`（647 行）、`server/src/main/java/com/aip/platform/skill/file/SkillFileNode.java`、`server/src/main/java/com/aip/platform/skill/file/SkillDirInitializer.java`。
- `server/src/main/java/com/aip/platform/skill/script/PythonScriptExecutor.java`、`server/src/main/java/com/aip/platform/skill/script/ScriptResult.java`。
- `web/src/api/skill.js`。
- `web/src/views/skill/list/index.vue`。

## Related Context

- `process/context/database/all-database.md`：技能、绑定、脚本与执行日志表结构。
- `process/context/auth/all-auth.md`：脚本运行权限与访问边界。
- `process/context/tests/all-tests.md`：导入导出与脚本执行测试。
- `process/features/agent/_GUIDE.md`：智能体与技能双向强耦合，工具循环变更必须同步脚本契约。

## Current Status

Status: needs-refactor

理由：五个核心类达到 480-650 行；五个内置官方技能目录当前为空；脚本执行本质是在服务端运行用户 Python 代码，仅靠权限与路径约束；近期仍在重构，尚未沉淀稳定基线。

## Folder Contents

```
process/features/skill/
  active/       -- 进行中的计划（每个任务放在 `{slug}_{date}/` 任务目录中）
  completed/    -- 已归档的计划
  backlog/      -- 延后或待启动的计划
```

计划、规格、报告与参考材料统一放在每个 `{slug}_{date}/` 任务目录内；不要创建同级的 `reports/` 或 `references/` 目录。
