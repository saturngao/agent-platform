# agent

<!-- Part of agent-platform -->

## Scope

智能体对话产品：定义系统提示词、开场白、绑定模型与工具集并发布，用户可进行多轮会话，消息落库并以 Markdown 与代码高亮渲染，回复通过 SSE 流式输出。智能体从模型输出中解析工具调用块，执行绑定技能脚本并回灌结果，是模型能力与技能脚本之间的对话式编排层。

## Key Source Files

- `server/src/main/java/com/aip/platform/agent/controller/AgentController.java`。
- `server/src/main/java/com/aip/platform/agent/service/IAgentService.java`、`server/src/main/java/com/aip/platform/agent/service/impl/AgentServiceImpl.java`（905 行，全仓最大）。
- `server/src/main/java/com/aip/platform/agent/entity/`、`server/src/main/java/com/aip/platform/agent/mapper/`、`server/src/main/java/com/aip/platform/agent/dto/`：`AgentDefinition`、`AgentConversation`、`AgentMessage`、`AgentChatRequest`、`AgentReplyDTO`。
- `web/src/api/agent.js`。
- `web/src/views/agent/list/index.vue`、`web/src/views/agent/chat/index.vue`。

## Related Context

- `process/context/uxui/all-uxui.md`：对话界面与流式渲染约定。
- `process/context/tests/all-tests.md`：会话、工具调用与 SSE 测试。
- `process/features/skill/_GUIDE.md`：智能体与技能双向强耦合，工具循环变更必须同步脚本契约。
- `process/features/llm-config/_GUIDE.md`：模型绑定与调用依赖。

## Current Status

Status: needs-refactor

理由：工具协议依赖从自由文本中解析约定代码块，容易漂移；新会话 ID 依靠前端刷新列表后取第一条兜底；存在未使用且把 token 拼进 URL 的 `EventSource` 函数；`AgentServiceImpl.java` 达 905 行。

## Folder Contents

```
process/features/agent/
  active/       -- 进行中的计划（每个任务放在 `{slug}_{date}/` 任务目录中）
  completed/    -- 已归档的计划
  backlog/      -- 延后或待启动的计划
```

计划、规格、报告与参考材料统一放在每个 `{slug}_{date}/` 任务目录内；不要创建同级的 `reports/` 或 `references/` 目录。
