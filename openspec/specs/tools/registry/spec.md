# registry Specification

## Purpose
定义工具/插件注册中心：统一注册内置工具、已发布工作流、技能脚本与 HTTP 插件，
以标准化 Schema 对外暴露，供智能体与工具节点复用。

## Requirements
### Requirement: Tool types
注册中心 SHALL 支持四种工具类型：`BUILTIN`（内置）、`WORKFLOW`（已发布工作流）、`SKILL_SCRIPT`（技能脚本）、
`CUSTOM_HTTP`（声明式 HTTP 插件）。

#### Scenario: List tools by type
- **WHEN** 用户在工具管理页按类型筛选 `WORKFLOW`
- **THEN** 列表只显示工作流类型的工具

### Requirement: Tool definition fields
每个工具 SHALL 包含编码、名称、描述、类型、入参 Schema、出参说明、所属部门与状态；编码全局唯一。

#### Scenario: Duplicate code rejected
- **WHEN** 新建工具时使用了已存在的编码
- **THEN** 系统拒绝并提示编码已存在

### Requirement: Builtin knowledge search tool
系统 SHALL 内置一个知识库检索工具，入参为 `query`（必填）与 `baseIds`（可选），返回检索到的片段文本。

#### Scenario: Search knowledge via tool
- **WHEN** 调用内置知识库检索工具，`query` 为"退款政策"
- **THEN** 返回按检索排序的片段文本

### Requirement: Workflow tools auto-register
发布工作流时，系统 SHALL 可将其注册为工具；注册时以工作流入参定义生成工具入参 Schema。

#### Scenario: Register a published workflow as tool
- **WHEN** 用户把已发布的工作流 W 注册为工具
- **THEN** 生成一个 `WORKFLOW` 类型工具，入参 Schema 由 W 的入参定义生成

#### Scenario: Register unpublished workflow
- **WHEN** 用户尝试注册一个从未发布的工作流
- **THEN** 系统拒绝并提示只能注册已发布的工作流

#### Scenario: Workflow unpublished invalidates tool
- **WHEN** 作为工具来源的工作流被下线
- **THEN** 对应工具不可被调用，调用时返回"来源工作流已下线"

### Requirement: Skill script tools
系统 SHALL 可把技能目录下的脚本注册为工具；入参 Schema 由脚本的参数说明（JSON 样例）推导。

#### Scenario: Register a skill script
- **WHEN** 用户把脚本 S 注册为工具
- **THEN** 生成 `SKILL_SCRIPT` 类型工具，参数说明作为 Schema 提示

#### Scenario: Script deleted
- **WHEN** 作为工具来源的脚本被删除
- **THEN** 对应工具标记为失效，不可被调用

### Requirement: Custom HTTP plugin
用户 SHALL 可创建声明式 HTTP 插件：配置方法、URL、请求头、参数映射（path/query/body）与返回提取路径，执行时发起请求并提取结果。

#### Scenario: Simple GET plugin
- **WHEN** 插件配置 GET `https://api.example.com/weather`，`city` 映射到 query，返回提取 `data.temp`
- **THEN** 调用 `{"city":"北京"}` 时请求该 URL 并返回提取到的值

#### Scenario: Non-2xx response
- **WHEN** 插件请求返回 500
- **THEN** 工具调用失败，错误包含状态码

#### Scenario: Variable rendering in URL
- **WHEN** URL 中包含 `{city}` 且调用时传入 `city=上海`
- **THEN** 请求 URL 中 `{city}` 被替换为 `上海`

### Requirement: OpenAPI import
用户 SHALL 可通过粘贴 OpenAPI 3.x JSON/YAML 文档导入 HTTP 插件，每个 `operation` 生成一个工具。

#### Scenario: Import OpenAPI document
- **WHEN** 用户导入一个含 3 个 operation 的 OpenAPI 文档
- **THEN** 生成 3 个 `CUSTOM_HTTP` 工具，参数与返回提取按文档自动填充

#### Scenario: Invalid OpenAPI document
- **WHEN** 导入的文档不是合法 OpenAPI 3.x
- **THEN** 系统拒绝并提示解析失败原因

### Requirement: Tool execution isolation by department
工具 SHALL 归属部门；用户只能使用本部门及下级部门的工具，超级管理员与全部数据权限角色除外。

#### Scenario: Use tool from another department
- **WHEN** 用户尝试把其它部门的工具绑定到智能体
- **THEN** 系统拒绝并提示无权使用该工具

### Requirement: Tool status
工具 SHALL 可启停；停用的工具不出现在可选列表，也不能被调用。

#### Scenario: Disable a tool
- **WHEN** 管理员停用工具 T
- **THEN** 智能体与工具节点均无法再调用 T

### Requirement: Tool test run
工具管理页 SHALL 提供试运行：输入参数后立即执行并展示结果、耗时与错误。

#### Scenario: Test a tool
- **WHEN** 用户在工具详情输入参数并点击测试
- **THEN** 页面展示执行结果与耗时；失败时展示错误信息
