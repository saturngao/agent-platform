# workflow

<!-- Part of agent-platform -->

## Scope

可视化 AI 工作流编排模块：在 Vue Flow 画布上拖拽连线八类节点（开始、大模型、条件分支、HTTP、数据变换、知识注入、智能体、结束），保存发布后由自研 DAG 引擎拓扑执行，支持 `{{变量}}` 渲染、环路保护、运行实例与节点级时间线。工作流把知识库、模型与智能体能力编排为可复用流程，是平台 AI 能力的组合层。

## Key Source Files

- `server/src/main/java/com/aip/platform/workflow/controller/WfDefinitionController.java`、`server/src/main/java/com/aip/platform/workflow/controller/WfInstanceController.java`。
- `server/src/main/java/com/aip/platform/workflow/service/`、`server/src/main/java/com/aip/platform/workflow/service/impl/`。
- `server/src/main/java/com/aip/platform/workflow/entity/`、`server/src/main/java/com/aip/platform/workflow/mapper/`、`server/src/main/java/com/aip/platform/workflow/dto/`：`WfDefinition`、`WfInstance`、`WfNodeRun`、`GraphDef`、`GraphNode`、`GraphEdge`。
- `server/src/main/java/com/aip/platform/workflow/engine/WorkflowEngine.java`（459 行）、`server/src/main/java/com/aip/platform/workflow/engine/NodeExecutor.java`、`server/src/main/java/com/aip/platform/workflow/engine/NodeType.java`、`server/src/main/java/com/aip/platform/workflow/engine/WorkflowContext.java`、`server/src/main/java/com/aip/platform/workflow/engine/SimpleConditionEvaluator.java`。
- `server/src/main/java/com/aip/platform/workflow/engine/executor/`：8 类节点执行器。
- `web/src/api/workflow.js`。
- `web/src/views/workflow/list/index.vue`、`web/src/views/workflow/designer/index.vue`、`web/src/views/workflow/instance/index.vue`。

## Related Context

- `process/context/uxui/all-uxui.md`：画布与节点编辑器交互约定。
- `process/context/database/all-database.md`：工作流定义、实例与节点运行表结构。
- `process/context/tests/all-tests.md`：DAG 执行与节点执行器测试。
- `process/features/knowledge/_GUIDE.md`：知识注入节点的运行时依赖。
- `process/features/llm-config/_GUIDE.md`：大模型节点的运行时依赖。
- `process/features/agent/_GUIDE.md`：智能体节点的运行时依赖。

## Current Status

Status: needs-refactor

理由：当前同步执行，`runAsync` 仅为预留且无消息中间件；HTTP 节点支持任意 URL、变量渲染与跟随重定向且无白名单；`AgentExecutor` 仍为 MVP 占位，仅委托 `LlmExecutor`；引擎主类 459 行。

## Folder Contents

```
process/features/workflow/
  active/       -- 进行中的计划（每个任务放在 `{slug}_{date}/` 任务目录中）
  completed/    -- 已归档的计划
  backlog/      -- 延后或待启动的计划
```

计划、规格、报告与参考材料统一放在每个 `{slug}_{date}/` 任务目录内；不要创建同级的 `reports/` 或 `references/` 目录。
