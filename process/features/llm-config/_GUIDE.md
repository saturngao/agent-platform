# llm-config

<!-- Part of agent-platform -->

## Scope

大模型配置中心，是平台的模型调用中枢：管理供应商与模型实例（OpenAI 兼容 endpoint、密钥、温度/topP、超时、流式与 JSON 开关）、一键默认、真实连通性测试以及按业务类型记录的调用日志。工作流 LLM 节点、智能体与 AI 总结均依赖本模块；未配置模型时由本模块提供统一提示。

## Key Source Files

- `server/src/main/java/com/aip/platform/llm/controller/LlmProviderController.java`、`server/src/main/java/com/aip/platform/llm/controller/LlmModelController.java`、`server/src/main/java/com/aip/platform/llm/controller/LlmCallLogController.java`。
- `server/src/main/java/com/aip/platform/llm/service/`、`server/src/main/java/com/aip/platform/llm/service/impl/`。
- `server/src/main/java/com/aip/platform/llm/entity/`、`server/src/main/java/com/aip/platform/llm/mapper/`：`LlmProvider`、`LlmModel`、`LlmCallLog`。
- `server/src/main/java/com/aip/platform/llm/client/LlmClient.java`、`server/src/main/java/com/aip/platform/llm/client/LlmMessage.java`、`server/src/main/java/com/aip/platform/llm/client/LlmResponse.java`。
- `web/src/api/llm.js`。
- `web/src/views/llm/provider/index.vue`、`web/src/views/llm/model/index.vue`、`web/src/views/llm/calllog/index.vue`。

## Related Context

- `process/context/database/all-database.md`：模型配置与调用日志表结构。
- `process/context/tests/all-tests.md`：模型连通性与调用链路测试。

## Current Status

Status: needs-refactor

理由：`openspec/specs/llm-gateway/spec.md` 记录 apiKey 明文、限流与上下文窗口字段不执行、WebClient Bean 未用而实际使用 JDK HttpClient、`llm_model_scope` 无实体与 Mapper 导致可见范围无效；`LlmClient.java` 约 400 行。

## Folder Contents

```
process/features/llm-config/
  active/       -- 进行中的计划（每个任务放在 `{slug}_{date}/` 任务目录中）
  completed/    -- 已归档的计划
  backlog/      -- 延后或待启动的计划
```

计划、规格、报告与参考材料统一放在每个 `{slug}_{date}/` 任务目录内；不要创建同级的 `reports/` 或 `references/` 目录。
