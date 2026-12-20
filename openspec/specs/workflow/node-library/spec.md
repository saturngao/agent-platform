# node-library Specification

## Purpose
定义工作流节点库中每种节点类型的配置契约与可观测执行行为，包括新增的循环、子流程、工具、
变量、人工介入与脚本节点，以及既有节点的能力增强。

## Requirements
### Requirement: Node type registry
系统 SHALL 支持以下节点类型：`start`、`end`、`llm`、`condition`、`http`、`code`、`knowledge`、`agent`、
`loop`、`subflow`、`tool`、`variable`、`question`、`script`。未注册的节点类型在保存或运行时 SHALL 被拒绝并指出节点名称。

#### Scenario: Unknown node type rejected
- **WHEN** 画布包含类型为 `foo` 的节点
- **THEN** 系统拒绝执行并提示节点配置了未知类型

### Requirement: LLM node
LLM 节点 SHALL 调用指定模型生成内容，支持系统提示词、用户提示词、温度、最大输出、输出变量名，
并支持结构化输出与图片输入。

#### Scenario: Basic generation
- **WHEN** LLM 节点配置了用户提示词 `把这段话翻译成英文：{{text}}`
- **THEN** 模型收到渲染后的提示词，节点输出模型返回的文本

#### Scenario: Structured output with schema
- **WHEN** LLM 节点配置了 JSON Schema 且模型支持结构化输出
- **THEN** 节点输出为符合该 Schema 的 JSON 对象，不符合时视为节点失败

#### Scenario: Structured output on unsupported model
- **WHEN** LLM 节点配置了 JSON Schema 但模型不支持结构化输出
- **THEN** 系统通过提示词约束要求模型输出 JSON，解析成功且符合 Schema 时输出对象，否则节点失败

#### Scenario: Image inputs
- **WHEN** LLM 节点配置了图片 URL 列表且模型支持视觉
- **THEN** 图片以多模态消息形式传给模型

#### Scenario: Image inputs on non-vision model
- **WHEN** LLM 节点配置了图片 URL 但模型不支持视觉
- **THEN** 节点执行前校验失败并提示该模型不支持图片输入

### Requirement: Condition node
条件节点 SHALL 按分支顺序求值，首个成立的分支决定走向；全部不成立时走默认分支。

#### Scenario: First matching branch wins
- **WHEN** 两个分支的条件同时成立
- **THEN** 只有第一个分支被采纳

#### Scenario: No branch matches with default
- **WHEN** 所有分支都不成立且配置了默认走向
- **THEN** 流程走向默认分支目标

### Requirement: HTTP node
HTTP 节点 SHALL 发起 HTTP 请求并输出响应，支持方法、URL、请求头、请求体、认证方式，以及超时配置。

#### Scenario: Request with Bearer auth
- **WHEN** 节点配置认证方式为 Bearer 且填写了令牌
- **THEN** 请求头携带 `Authorization: Bearer <token>`

#### Scenario: Request with API key header
- **WHEN** 节点配置认证方式为 API Key，头名称 `X-Api-Key`
- **THEN** 请求头携带 `X-Api-Key: <key>`

#### Scenario: Non-2xx response
- **WHEN** 响应状态码 >= 400
- **THEN** 节点失败，错误信息包含状态码与截断后的响应体

#### Scenario: Response parsing
- **WHEN** 响应体是合法 JSON
- **THEN** 节点输出解析后的对象；否则输出原始文本

### Requirement: Code node
数据变换节点 SHALL 继续支持模板渲染、取值路径、数组拼接三种受控变换，不执行任意脚本。

#### Scenario: Template transform
- **WHEN** 变换方式为模板渲染
- **THEN** 输出为模板经变量渲染后的字符串

#### Scenario: Path transform
- **WHEN** 变换方式为取值路径且路径为 `data.items.0.name`
- **THEN** 输出为按路径取到的值

### Requirement: Knowledge node
知识库节点 SHALL 按知识库 ID 列表与检索词召回片段，检索为空时回退到静态内容。

#### Scenario: Retrieval hit
- **WHEN** 配置了知识库与检索词且检索到内容
- **THEN** 节点输出检索到的片段文本

#### Scenario: Retrieval miss falls back
- **WHEN** 检索无结果且配置了静态内容
- **THEN** 节点输出静态内容

### Requirement: Loop node
循环节点 SHALL 包含一个循环体子图，支持 `while`（按条件重复）与 `forEach`（按数组逐项）两种模式，
并输出聚合结果与迭代次数。

#### Scenario: While loop
- **WHEN** 循环模式为 `while`，break 条件引用循环体内节点输出
- **THEN** 每次迭代结束后求值 break 条件，成立则退出

#### Scenario: For-each exposes current item
- **WHEN** 循环模式为 `forEach`
- **THEN** 循环体内节点可通过当前项变量引用本次迭代的元素与下标

### Requirement: Subflow node
子流程节点 SHALL 调用另一个已发布工作流的最新发布快照，入参按目标工作流的入参定义校验，输出为目标工作流的输出。

#### Scenario: Call a published workflow
- **WHEN** 子流程节点指向工作流 X（已发布）并传入其入参
- **THEN** 系统执行 X 的最新发布快照，节点输出 X 的输出，X 的实例记录触发来源为子流程

#### Scenario: Target workflow unpublished
- **WHEN** 子流程节点指向的工作流没有任何发布快照
- **THEN** 节点失败并提示目标工作流未发布

#### Scenario: Self reference rejected
- **WHEN** 保存时子流程节点指向的工作流是自身，或调用链形成环
- **THEN** 系统拒绝保存并提示存在循环引用

### Requirement: Tool node
工具节点 SHALL 调用一个已注册工具，参数经变量渲染后按工具的入参 Schema 校验，输出为工具返回结果。

#### Scenario: Call a tool
- **WHEN** 工具节点指向已启用工具 T 并传入符合 Schema 的参数
- **THEN** 节点输出 T 的返回结果

#### Scenario: Tool arguments invalid
- **WHEN** 传入参数不符合工具入参 Schema
- **THEN** 节点失败并指出不符合的字段

#### Scenario: Tool disabled
- **WHEN** 工具节点指向的工具已停用
- **THEN** 节点失败并提示工具已停用

### Requirement: Variable node
变量节点 SHALL 支持赋值与聚合两种操作，把结果写入指定输出变量。

#### Scenario: Assign a value
- **WHEN** 变量节点操作为赋值，值为 `{{llm_1.output}}`
- **THEN** 输出变量为渲染后的值

#### Scenario: Aggregate loop outputs
- **WHEN** 变量节点操作为聚合，来源为循环节点的输出数组，聚合方式为拼接
- **THEN** 输出变量为按分隔符拼接后的字符串

### Requirement: Question node pauses for human input
人工介入节点 SHALL 暂停实例并等待人工回复，回复后实例从该节点继续执行。

#### Scenario: Pause and resume
- **WHEN** 流程执行到人工介入节点
- **THEN** 实例状态变为 WAITING，创建一条待回复的问题记录；回复后节点输出回复内容，实例恢复 RUNNING 并继续

#### Scenario: Resume a non-waiting question
- **WHEN** 对已回复或已取消的问题再次回复
- **THEN** 系统拒绝操作并提示该问题已处理

### Requirement: Script node
脚本节点 SHALL 执行一段 Python 代码，入参以 JSON 形式传入，输出为脚本标准输出的 JSON 或文本，执行受沙箱约束。

#### Scenario: Script returns JSON
- **WHEN** 脚本向标准输出打印合法 JSON
- **THEN** 节点输出解析后的对象

#### Scenario: Script exits non-zero
- **WHEN** 脚本以非零退出码结束
- **THEN** 节点失败，错误信息包含截断后的 stderr

#### Scenario: Script times out
- **WHEN** 脚本执行超过配置的超时
- **THEN** 脚本进程树被终止，节点失败并提示超时

### Requirement: Agent node loads agent definition
智能体节点 SHALL 按 `agentId` 加载智能体定义（含其发布快照）并执行一次对话，输出回复内容；
不再退化为普通 LLM 节点。

#### Scenario: Agent node invokes a published agent
- **WHEN** 智能体节点指向已发布智能体 A，输入为 `{{question}}`
- **THEN** 节点以 A 的发布快照配置执行对话，输出 A 的回复

#### Scenario: Agent node without agentId
- **WHEN** 智能体节点未配置 `agentId`
- **THEN** 节点失败并提示未选择智能体

### Requirement: End node output
结束节点 SHALL 按输出模板渲染最终输出，未配置模板时输出最后一个节点的输出。

#### Scenario: Output template
- **WHEN** 结束节点配置输出模板 `结果：{{llm_1.output}}`
- **THEN** 实例输出为渲染后的字符串

### Requirement: Start node inputs
开始节点 SHALL 声明流程入参，入参定义包含名称、类型、是否必填与默认值；运行时按定义校验入参。

#### Scenario: Required input missing
- **WHEN** 开始节点声明 `text` 为必填，运行时未提供
- **THEN** 系统拒绝运行并提示缺少必填入参 `text`

#### Scenario: Default value applied
- **WHEN** 开始节点声明 `lang` 默认值为 `zh`，运行时未提供
- **THEN** 入参 `lang` 取值为 `zh`
