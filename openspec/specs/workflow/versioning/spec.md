# versioning Specification

## Purpose
定义工作流与智能体的发布快照机制：发布时冻结不可变版本，运行时始终使用已发布快照，
并支持历史版本查看与回滚，保证线上行为不受编辑影响。

## Requirements
### Requirement: Publish creates an immutable snapshot
发布工作流或智能体时，系统 SHALL 把当前完整配置冻结为一个新的不可变版本快照，版本号递增。

#### Scenario: First publish
- **WHEN** 草稿工作流首次发布
- **THEN** 生成版本号 1 的快照，包含发布时的画布、入参定义、绑定技能等全部配置

#### Scenario: Subsequent publish
- **WHEN** 已发布 v1 的工作流修改画布后再次发布
- **THEN** 生成版本号 2 的新快照，v1 保持不变

### Requirement: Snapshot content
工作流快照 SHALL 包含画布定义、入参定义、绑定的技能 ID 列表；智能体快照 SHALL 包含模型 ID、提示词、开场白、
参数覆盖、工具列表、知识库 ID 列表、技能 ID 列表、编排模式与工作流绑定。

#### Scenario: Workflow snapshot fields
- **WHEN** 查看工作流某个版本的快照
- **THEN** 可读到该版本的画布 JSON、入参定义、技能 ID 列表、版本号、发布人与发布时间

#### Scenario: Agent snapshot fields
- **WHEN** 查看智能体某个版本的快照
- **THEN** 可读到该版本的模型、提示词、工具、知识库、技能、编排模式与关联工作流 ID

### Requirement: Runs always use the published snapshot
运行工作流或与智能体对话时，系统 SHALL 使用其最新发布快照，而非当前草稿。

#### Scenario: Draft edits do not affect running version
- **WHEN** 工作流已发布 v1，用户修改草稿提示词但未发布，然后运行
- **THEN** 执行使用 v1 快照的提示词，修改后的草稿不生效

#### Scenario: Run an unpublished workflow from designer
- **WHEN** 用户在设计器中试运行一个从未发布的工作流
- **THEN** 系统以当前草稿执行，并在结果中标记为草稿运行

### Requirement: Draft execution requires explicit intent
除设计器试运行外，系统 SHALL 拒绝运行从未发布的工作流或智能体。

#### Scenario: API call to unpublished workflow
- **WHEN** 外部系统通过开放接口调用一个从未发布的工作流
- **THEN** 系统返回错误并提示该工作流未发布

### Requirement: Instance records the snapshot version
每条运行实例 SHALL 记录其使用的快照版本号。

#### Scenario: Instance shows version
- **WHEN** 查看一条实例详情
- **THEN** 可看到该实例使用的版本号

### Requirement: Version history and rollback
系统 SHALL 提供版本历史列表，并允许把指定历史版本的配置回滚为当前草稿。

#### Scenario: List versions
- **WHEN** 用户打开工作流的版本历史
- **THEN** 看到按版本号倒序的列表，含版本号、发布人、发布时间、变更说明

#### Scenario: Rollback to previous version
- **WHEN** 用户选择回滚到 v1
- **THEN** 当前草稿被替换为 v1 的配置，线上仍运行最新发布版本直到再次发布

#### Scenario: Rollback does not publish
- **WHEN** 用户回滚到 v1 后未发布
- **THEN** 线上运行版本仍为最新发布版本

### Requirement: Unpublish
系统 SHALL 允许下线已发布的对象；下线后调用 SHALL 被拒绝，历史实例与快照保留。

#### Scenario: Unpublish then call
- **WHEN** 工作流被下线后，外部系统调用它
- **THEN** 系统返回错误并提示该工作流已下线

### Requirement: Existing published definitions get a baseline snapshot
升级时，对已有 `published=1` 的工作流与 `status=1` 的智能体，系统 SHALL 以其当前配置生成基线快照，无需用户重新发布。

#### Scenario: Migration creates baseline
- **WHEN** 执行升级脚本后查看一个已发布的老工作流
- **THEN** 它拥有一个版本号为 1 的基线快照，内容与升级前的配置一致，运行行为不变
