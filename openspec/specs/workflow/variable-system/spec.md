# variable-system Specification

## Purpose
定义工作流变量的引用语法、作用域与兼容规则：以节点为命名空间引用上游输出，
支持嵌套路径、循环作用域变量，并保持对旧版扁平写法的兼容。

## Requirements
### Requirement: Namespaced node output reference
系统 SHALL 支持 `{{<nodeId>.output}}` 引用某节点的完整输出，以及 `{{<nodeId>.output.<path>}}` 引用输出内的嵌套字段。

#### Scenario: Reference full output
- **WHEN** 提示词中包含 `{{llm_1.output}}`
- **THEN** 渲染时替换为节点 `llm_1` 的输出值

#### Scenario: Reference nested field
- **WHEN** 节点 `http_1` 输出为 `{"data":{"items":[{"name":"A"}]}}`，引用 `{{http_1.output.data.items.0.name}}`
- **THEN** 渲染结果为 `A`

### Requirement: Flat legacy reference compatibility
系统 SHALL 继续支持旧写法 `{{<outputVar>}}`：按节点的 `outputVar` 名称或节点 ID 查找输出。

#### Scenario: Reference by outputVar
- **WHEN** 节点配置 `outputVar` 为 `summary`，引用 `{{summary}}`
- **THEN** 渲染时取该节点的输出

#### Scenario: Reference by node id
- **WHEN** 节点 `code_2` 未配置 `outputVar`，引用 `{{code_2}}`
- **THEN** 渲染时取节点 `code_2` 的输出

### Requirement: Reference precedence
当扁平写法与命名空间写法指向不同来源时，系统 SHALL 按"命名空间路径 → 完整 key 的扁平变量 → 扁平变量的嵌套路径"顺序解析。

#### Scenario: Namespaced wins over flat
- **WHEN** 存在名为 `a.b` 的扁平变量，同时存在节点 `a`，引用 `{{a.b}}`
- **THEN** 系统解析为节点 `a` 的输出中字段 `b`（若节点 `a` 不存在则回退到扁平变量）

### Requirement: Missing reference handling
引用的变量不存在时，系统 SHALL 保留占位符原样输出，并记录一条警告；引用节点存在但该节点未执行时 SHALL 视为不存在。

#### Scenario: Unknown variable kept as-is
- **WHEN** 提示词引用 `{{not_exist}}`
- **THEN** 渲染结果保留 `{{not_exist}}`，执行记录中出现警告

#### Scenario: Referenced node not executed
- **WHEN** 引用 `{{llm_skipped.output}}`，而 `llm_skipped` 因分支未命中未执行
- **THEN** 渲染结果保留占位符原样

### Requirement: Complex value serialization
引用值为对象或数组时，系统 SHALL 序列化为 JSON 字符串后替换；字符串、数字、布尔值按字面替换。

#### Scenario: Object reference
- **WHEN** 引用的值为 `{"a":1}`
- **THEN** 渲染结果为 `{"a":1}` 的 JSON 文本

### Requirement: Loop scope variables
循环体内 SHALL 可访问当前迭代变量：`item`（当前元素）、`index`（下标）、`iteration`（迭代序号），循环体外的节点不可访问。

#### Scenario: Access current item inside loop
- **WHEN** forEach 循环体内节点引用 `{{item}}` 与 `{{index}}`
- **THEN** 分别得到本次迭代的元素与下标

#### Scenario: Loop variables outside loop body
- **WHEN** 循环体外的节点引用 `{{item}}`
- **THEN** 渲染结果保留占位符原样

### Requirement: System variables
系统 SHALL 提供内置系统变量：`sys.instanceId`、`sys.userId`、`sys.username`、`sys.triggerType`、`sys.startTime`。

#### Scenario: Reference instance id
- **WHEN** HTTP 节点 URL 中包含 `{{sys.instanceId}}`
- **THEN** 请求时替换为当前实例 ID

### Requirement: Variable tree inspection
系统 SHALL 在设计器中提供变量树，展示每个节点声明或产生的输出及其结构，用于选择引用。

#### Scenario: Browse upstream variables
- **WHEN** 用户在设计器中打开某节点的引用选择器
- **THEN** 变量树列出该节点全部上游节点的输出变量及其已知字段

### Requirement: Conversation variables in agent workflow mode
工作流模式智能体运行时，系统 SHALL 提供会话变量 `conv.userId`、`conv.inputs.<name>`，其中 `inputs` 为会话中已收集的变量。

#### Scenario: Read conversation input
- **WHEN** 工作流节点引用 `{{conv.inputs.topic}}`，会话中 `topic` 已赋值为 `周报`
- **THEN** 渲染结果为 `周报`

### Requirement: Write conversation variable
工作流模式智能体 SHALL 支持通过变量节点把值写入会话变量，写入后在同一会话后续轮次可读。

#### Scenario: Persist variable across turns
- **WHEN** 第 1 轮工作流把 `topic` 写入会话变量，第 2 轮引用 `{{conv.inputs.topic}}`
- **THEN** 第 2 轮渲染得到第 1 轮写入的值
