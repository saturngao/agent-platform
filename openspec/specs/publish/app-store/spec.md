# app-store Specification

## Purpose
定义应用广场：已发布的工作流与智能体以应用形式集中展示，用户可浏览、搜索、收藏与直接使用，
并具备可选的发布审核与应用使用统计。

## Requirements
### Requirement: Store lists published apps
应用广场 SHALL 展示所有状态为已发布且标记为"上架"的工作流与智能体，按分类分组，支持按名称与描述搜索。

#### Scenario: Browse by category
- **WHEN** 用户打开广场并选择分类"办公"
- **THEN** 列表只显示该分类下已上架的应用

#### Scenario: Search apps
- **WHEN** 用户搜索"周报"
- **THEN** 列表显示名称或描述包含"周报"的应用

#### Scenario: Unpublished apps hidden
- **WHEN** 智能体处于草稿或已停用状态
- **THEN** 该智能体不出现在广场

### Requirement: Use app from store
用户 SHALL 可从广场直接使用应用：智能体进入对话页，工作流打开运行弹窗填写入参后运行。

#### Scenario: Open agent chat from store
- **WHEN** 用户点击一个智能体应用的"使用"
- **THEN** 进入该智能体的对话页

#### Scenario: Run workflow from store
- **WHEN** 用户点击一个工作流应用的"使用"，填写入参并运行
- **THEN** 生成一条运行实例，页面展示执行结果

### Requirement: Favorite apps
用户 SHALL 可收藏/取消收藏应用，并在"我的收藏"中查看。

#### Scenario: Favorite an app
- **WHEN** 用户收藏应用 A
- **THEN** "我的收藏"中显示 A

#### Scenario: Unfavorite an app
- **WHEN** 用户取消收藏 A
- **THEN** A 从"我的收藏"中消失

### Requirement: App detail page
每个应用 SHALL 有详情页，展示名称、图标、描述、使用说明、作者、当前版本、使用次数与收藏数。

#### Scenario: View detail
- **WHEN** 用户打开应用详情
- **THEN** 看到名称、描述、作者、版本号、使用次数与收藏数

### Requirement: Usage statistics
系统 SHALL 记录每个应用的使用次数与最近使用时间，并在详情页展示。

#### Scenario: Counter increments
- **WHEN** 用户使用应用一次
- **THEN** 该应用使用次数 +1，最近使用时间更新

### Requirement: Optional publish audit
系统 SHALL 提供发布审核开关；开启后发布操作变为"提交审核"，审核通过后才生成发布快照并上架。

#### Scenario: Audit disabled by default
- **WHEN** 审核开关关闭，用户点击发布
- **THEN** 直接发布，行为与无审核时一致

#### Scenario: Submit for review
- **WHEN** 审核开关开启，用户点击发布
- **THEN** 对象进入"待审核"状态，不生成快照，不可被使用

#### Scenario: Approve
- **WHEN** 管理员审核通过
- **THEN** 生成发布快照，对象状态变为已发布

#### Scenario: Reject
- **WHEN** 管理员驳回并填写原因
- **THEN** 对象回到草稿状态，创建人可看到驳回原因

### Requirement: Store listing toggle
已发布对象 SHALL 可单独控制是否在广场上架；下架后不出现在广场，但仍可通过 API 调用。

#### Scenario: Delist an app
- **WHEN** 作者把已发布的智能体设为"不上架"
- **THEN** 广场不再显示它，持有密钥的 API 调用仍可成功
