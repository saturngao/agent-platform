# LLM Gateway Specification

## Purpose

描述大模型配置中心与统一调用层的当前行为：供应商与模型实例管理、默认模型选择、连通性测试、OpenAI 兼容协议的同步与流式调用，以及调用日志与已知边界。该能力是工作流、智能体与 AI 总结的共同依赖。

## Requirements

### Requirement: 供应商与模型实例管理

系统 MUST 支持供应商与模型实例的增删改查。模型实例 MUST 配置 endpoint、API Key、上游模型标识、模型类型（chat/embedding/rerank）、温度、topP、最大输出、超时与流式/JSON 输出开关；供应商 MUST 覆盖 openai、deepseek、qwen、zhipu、agicto、ollama 与 custom。

#### Scenario: 新增模型实例

- **WHEN** 管理员提交合法的模型配置
- **THEN** 模型入库并出现在模型下拉选项中

#### Scenario: 查询模型列表

- **WHEN** 调用方请求模型列表
- **THEN** 每个模型的 API Key 以首 4 位与末 4 位保留、中间掩码的形式返回

#### Scenario: 修改模型时留空密钥

- **WHEN** 编辑模型时 API Key 字段留空
- **THEN** 原有 API Key 保持不变

### Requirement: 默认模型

系统 MUST 支持一键将某模型设为默认，并提供查询默认模型的接口；当业务能力未显式指定模型时 MUST 使用当前默认模型。

#### Scenario: 设为默认

- **WHEN** 管理员对某模型执行设为默认
- **THEN** 该模型成为全局默认，原默认模型取消默认标记

#### Scenario: 未配置可用模型

- **WHEN** 工作流 LLM 节点、智能体对话或 AI 总结发起调用但无可用模型
- **THEN** 返回提示"尚未配置可用的大模型"

### Requirement: 连通性测试

系统 MUST 提供模型连通性测试接口，真实发送一条请求并返回上游返回内容与耗时。

#### Scenario: 测试成功

- **WHEN** 管理员对配置正确的模型执行测试
- **THEN** 返回上游响应内容与本次请求耗时

#### Scenario: 测试失败

- **WHEN** endpoint 不可达或 API Key 无效
- **THEN** 返回错误信息与耗时，测试调用同样计入调用日志

### Requirement: 统一调用协议

系统 MUST 以 OpenAI 兼容协议调用上游，endpoint 缺省时自动补全 `/chat/completions`；MUST 同时支持同步调用与 SSE 流式调用；每次调用 MUST 异步记录业务类型、业务标识、耗时、token 消耗与成败状态到调用日志。

#### Scenario: 同步调用

- **WHEN** 业务能力请求同步生成
- **THEN** 系统向上游发送 chat 请求并返回完整文本结果

#### Scenario: 流式调用

- **WHEN** 智能体对话请求流式输出
- **THEN** 系统按 `data:` 行解析上游 SSE 并持续向下游推送内容

#### Scenario: 调用日志落库

- **WHEN** 任意模型调用完成或失败
- **THEN** 调用日志异步写入，包含 biz_type 与 biz_id

### Requirement: 当前调用边界

当前基线 MUST 保持以下边界，除非通过变更显式修改：API Key 以明文存入数据库；模型上的限流字段与上下文窗口字段存在但不执行；已声明的 WebClient Bean 未被调用链路使用，实际使用 JDK HttpClient；模型可见范围表存在但缺少对应实体与映射器，不产生可见范围过滤。

#### Scenario: 存储 API Key

- **WHEN** 管理员保存模型配置
- **THEN** API Key 以明文形式写入模型表

#### Scenario: 配置限流字段

- **WHEN** 为模型设置限流或上下文窗口数值
- **THEN** 调用链路不按该数值拦截或截断请求

#### Scenario: 配置模型可见范围

- **WHEN** 尝试按用户、角色或部门限制模型可见性
- **THEN** 该配置不影响模型列表与选择结果
