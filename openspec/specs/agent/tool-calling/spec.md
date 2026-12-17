# tool-calling Specification

## Purpose
定义智能体与大模型之间的工具调用协议：优先使用 OpenAI 标准 function calling，
对不支持该能力的模型自动降级为提示词约定方式，并保证两种方式对外行为一致。

## Requirements
### Requirement: Standard function calling
当模型标记为支持工具调用时，系统 SHALL 以 OpenAI 标准 `tools` 参数传递工具定义，并解析响应中的 `tool_calls`。

#### Scenario: Model requests a tool call
- **WHEN** 模型响应中包含 `tool_calls`
- **THEN** 系统按 `function.name` 与解析后的 `function.arguments` 执行对应工具

#### Scenario: Multiple tool calls in one response
- **WHEN** 模型一次响应中请求调用 2 个工具
- **THEN** 系统按顺序执行两者，并以两条 `tool` 角色消息回灌结果

#### Scenario: Tool call id echoed back
- **WHEN** 回灌工具结果
- **THEN** 结果消息携带与请求一致的 `tool_call_id`

### Requirement: Model capability flag
模型配置 SHALL 提供是否支持工具调用的标记；未标记的模型视为不支持。

#### Scenario: Unflagged model uses fallback
- **WHEN** 模型未勾选"支持工具调用"
- **THEN** 系统不发送 `tools` 参数，改用提示词约定方式

### Requirement: Prompt-based fallback
对不支持 function calling 的模型，系统 SHALL 在系统提示词中追加工具清单与调用格式说明，并从回复文本中解析工具调用。

#### Scenario: Parse tool block
- **WHEN** 模型回复包含 ```tool {"tool":"T","args":{}} ``` 代码块
- **THEN** 系统解析出工具 T 与参数并执行

#### Scenario: Parse bare JSON
- **WHEN** 模型回复整段就是一个 `{"tool":"T","args":{}}` JSON
- **THEN** 系统解析并执行

#### Scenario: No tool call in text
- **WHEN** 回复中不含工具调用块
- **THEN** 视为最终答案

### Requirement: Fallback protocol compatibility
提示词约定方式 SHALL 保持现有 ```tool 代码块协议格式与规则不变。

#### Scenario: Existing agent keeps working
- **WHEN** 升级前已绑定技能脚本的智能体在升级后对话
- **THEN** 工具调用仍按原有代码块格式被正确解析执行

### Requirement: Unknown tool name
当模型请求的工具不在可用工具列表中，系统 SHALL 不执行任何操作，并把"工具不存在"作为工具结果回灌。

#### Scenario: Hallucinated tool
- **WHEN** 模型请求调用未绑定的工具 `X`
- **THEN** 系统回灌"工具 X 不存在"的提示，由模型修正

### Requirement: Invalid tool arguments
工具参数不符合 Schema 时，系统 SHALL 不执行工具，把校验错误回灌给模型。

#### Scenario: Missing required argument
- **WHEN** 工具 T 要求 `query` 必填，模型未传
- **THEN** 系统回灌"参数 query 必填"，T 未被执行

### Requirement: Tool definitions expose JSON Schema
每个提供给模型的工具 SHALL 包含名称、描述与 JSON Schema 格式的参数定义，名称符合 function calling 命名约束（`^[a-zA-Z0-9_-]{1,64}$`）。

#### Scenario: Tool name sanitized
- **WHEN** 技能脚本编码为 `cost.report`（含点号）
- **THEN** 暴露给模型的工具名被替换为 `cost_report`，调用时映射回原脚本

### Requirement: Tool call result size limit
工具结果回灌给模型前 SHALL 被截断到配置的最大字符数，并标记已截断。

#### Scenario: Large result truncated
- **WHEN** 工具返回 50000 字符
- **THEN** 回灌内容被截断到上限并附加"已截断"提示
