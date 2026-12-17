# orchestration Specification

## Purpose
定义智能体的两种编排模式（单轮对话与工作流编排）、自主规划循环的执行行为、会话级变量与消息记录，
使智能体能够多步调用工具并完成复杂任务。

## Requirements
### Requirement: Agent modes
智能体 SHALL 支持两种编排模式：`chat`（单轮对话，现有行为）与 `workflow`（工作流编排）。创建时指定，可修改。

#### Scenario: Default mode is chat
- **WHEN** 创建智能体时未指定编排模式
- **THEN** 默认为 `chat` 模式

#### Scenario: Workflow mode requires a workflow
- **WHEN** 保存 `workflow` 模式智能体但未关联工作流
- **THEN** 系统拒绝保存并提示必须关联一个工作流

### Requirement: Chat mode agentic loop
`chat` 模式智能体 SHALL 以自主循环方式工作：模型决定是否调用工具，系统执行工具并把结果回灌，直到模型给出最终答案或达到轮数上限。

#### Scenario: Single tool call then answer
- **WHEN** 模型判断需要调用工具 T，T 返回结果后模型给出最终答案
- **THEN** 用户收到最终答案，消息记录中可查看工具 T 的调用参数与结果

#### Scenario: Multiple tool calls in sequence
- **WHEN** 模型连续调用工具 A、B 后给出答案
- **THEN** 系统按顺序执行 A、B 并分别回灌结果，最终答案基于两者结果

#### Scenario: No tool needed
- **WHEN** 模型判断无需调用工具
- **THEN** 直接返回答案，行为与现有单次调用一致

#### Scenario: Tool round limit reached
- **WHEN** 模型持续请求调用工具且达到配置的最大轮数
- **THEN** 系统要求模型基于已有结果直接作答，不再执行新的工具调用

#### Scenario: Tool execution error is fed back
- **WHEN** 工具执行失败
- **THEN** 失败原因作为工具结果回灌给模型，由模型决定重试、换工具或告知用户

### Requirement: Workflow mode execution
`workflow` 模式智能体 SHALL 把每条用户消息作为入参运行其关联工作流的最新发布快照，并把工作流输出作为回复。

#### Scenario: Run workflow per message
- **WHEN** 用户向 `workflow` 模式智能体发送消息
- **THEN** 系统运行其关联工作流，入参包含用户消息与会话变量，回复为工作流输出

#### Scenario: Workflow pauses for input
- **WHEN** 关联工作流执行到人工介入节点
- **THEN** 智能体回复该节点的提问，实例进入等待；用户下一条消息作为回复使工作流继续

#### Scenario: Workflow fails
- **WHEN** 关联工作流执行失败
- **THEN** 智能体回复失败提示，消息记录状态为失败并保存错误原因

### Requirement: Agent tools
智能体 SHALL 可绑定若干工具，工具来源为工具注册中心（内置工具、已发布工作流、技能脚本、HTTP 插件）；运行时把工具描述提供给模型。

#### Scenario: Bind tools
- **WHEN** 用户为智能体勾选 3 个工具并保存
- **THEN** 对话时模型收到这 3 个工具的名称、描述与参数 Schema

#### Scenario: Tool unavailable at runtime
- **WHEN** 绑定的某个工具在运行时已停用
- **THEN** 该工具不提供给模型，其余工具正常可用

### Requirement: Workflow as agent tool
已发布工作流 SHALL 可作为工具被智能体调用；调用时按工作流入参定义校验，返回工作流输出。

#### Scenario: Agent calls a workflow tool
- **WHEN** 模型调用工作流工具 W，参数为 `{"topic":"周报"}`
- **THEN** 系统运行 W，W 的实例记录触发来源为该智能体，工具结果为 W 的输出

### Requirement: Knowledge and skills retained
智能体 SHALL 继续支持绑定知识库（对话时检索注入）与技能（SKILL.md 注入系统提示词），行为与现有保持一致。

#### Scenario: Knowledge retrieval in chat
- **WHEN** 智能体绑定了知识库且用户提问命中文档
- **THEN** 检索片段作为参考资料注入上下文

### Requirement: Conversation variables
智能体 SHALL 支持定义会话级变量（名称、类型、默认值），变量值按会话持久化，可在提示词与工作流节点中引用和写入。

#### Scenario: Default variable value
- **WHEN** 智能体定义变量 `lang` 默认 `zh`，新会话首轮引用 `{{conv.inputs.lang}}`
- **THEN** 渲染为 `zh`

#### Scenario: Variables persisted per conversation
- **WHEN** 会话 C1 写入 `topic=周报`，同一用户打开另一会话 C2
- **THEN** C2 中 `topic` 仍为默认值

### Requirement: Message records show tool calls
助手消息 SHALL 记录本轮发生的工具调用（工具名、参数、结果摘要、耗时），前端可展示调用过程。

#### Scenario: Inspect tool calls of a reply
- **WHEN** 用户查看一条包含工具调用的助手消息
- **THEN** 可看到每个工具调用的名称、入参、结果摘要与耗时

### Requirement: Streaming reply
智能体对话 SHALL 支持流式输出：工具调用阶段推送调用状态事件，最终答案阶段推送文本增量。

#### Scenario: Stream with tool call
- **WHEN** 以流式方式对话且模型先调用工具
- **THEN** 客户端先收到"正在调用工具 X"事件，再收到最终答案的文本增量，最后收到结束标记

#### Scenario: Stream error
- **WHEN** 流式对话过程中出错
- **THEN** 客户端收到错误事件与结束标记，连接正常关闭

### Requirement: Agent status lifecycle
智能体 SHALL 具备草稿、已发布、已停用三种状态；仅已发布状态可被使用（对话、作为工具、出现在广场）。

#### Scenario: Chat with unpublished agent
- **WHEN** 用户尝试与草稿状态的智能体对话
- **THEN** 系统拒绝并提示该智能体未发布

#### Scenario: Disable agent
- **WHEN** 管理员停用智能体
- **THEN** 对话与工具调用均被拒绝，历史会话保留

### Requirement: Delete agent cascades
删除智能体 SHALL 级联删除其会话、消息与快照。

#### Scenario: Delete with conversations
- **WHEN** 删除一个有 3 个会话的智能体
- **THEN** 智能体、3 个会话及其消息、全部快照都被删除
