# jira/releases-roadmap 增量规范

## Purpose

定义 JIRA 版本（Release）管理、Issue 与版本的关联、版本发布与发布说明，以及路线图/甘特式时间线视图的行为。

## ADDED Requirements

### Requirement: 版本管理
版本 SHALL 属于单个项目，含名称、发布日期、描述与状态（未发布、已发布、已归档）；支持创建、编辑、删除（仅未发布且无 Issue 关联时可物理删除，否则逻辑删除需确认）。

#### Scenario: 创建版本
- **WHEN** 具备 `jira:release:add` 权限的用户在 NRM 项目创建版本 v1.2.0
- **THEN** 版本创建成功并出现在项目版本列表

#### Scenario: 删除已发布版本被阻止
- **WHEN** 用户尝试删除已发布版本 v1.0.0
- **THEN** 系统返回业务错误，建议改用归档

### Requirement: Issue 关联版本
Issue SHALL 可设置"影响版本"与"修复版本"（均可多个）；版本详情必须（MUST）展示按修复版本聚合的 Issue 状态统计（按状态类别分组计数）。

#### Scenario: 修复版本聚合
- **WHEN** 3 个 Issue 的修复版本为 v1.2.0，其中 1 个已完成
- **THEN** v1.2.0 详情显示未完成 2 / 已完成 1

### Requirement: 版本发布
发布版本时系统 MUST 校验：修复版本为该版本且未完成的 Issue 已被移出或明确允许遗留；发布后版本状态变为已发布，发布时间被记录；已发布版本不可（MUST NOT）再向其添加新的修复 Issue。

#### Scenario: 带未完成 Issue 发布
- **WHEN** v1.2.0 仍有 2 个未完成 Issue 且用户未选择"允许遗留"
- **THEN** 系统返回业务错误并列出未完成的 Issue 编号

#### Scenario: 发布后禁止新增关联
- **WHEN** 版本已发布，用户将某 Issue 的修复版本设为该版本
- **THEN** 系统返回业务错误"版本已发布"

### Requirement: 发布说明
版本 SHALL 支持发布说明：系统自动按 Issue 类型与摘要生成草稿，用户可编辑保存；发布说明可（MAY）通过 `jira/ai-assistance` 能力生成润色版本；随版本发布保持只读快照。

#### Scenario: 自动生成发布说明草稿
- **WHEN** v1.2.0 关联 6 个已完成 Issue，用户点击"生成发布说明"
- **THEN** 系统按类型分组输出含编号与标题的草稿供编辑

### Requirement: 版本归档
已发布或未发布版本 SHALL 可归档；归档版本在版本下拉与路线图中隐藏，其历史数据在版本列表（含归档）中可查。

#### Scenario: 归档版本隐藏
- **WHEN** v1.0.0 被归档，用户为 Issue 选择修复版本
- **THEN** 版本下拉不含 v1.0.0

### Requirement: 路线图时间线视图
路线图 SHALL 以时间线（甘特式）展示：横轴为日期，按 Epic 或版本分组，Issue 条带显示计划开始/截止区间，逾期（截止日期已过且未完成）标红；支持按经办人切换泳道；无日期 Issue 不出现在时间线。

#### Scenario: 逾期 Issue 标红
- **WHEN** NRM-3 截止日期为昨天且状态未完成
- **THEN** 时间线中 NRM-3 条带以红色/警示样式呈现

#### Scenario: 无日期 Issue 不展示
- **WHEN** NRM-4 未设置任何日期，用户查看路线图
- **THEN** 时间线不含 NRM-4

### Requirement: 时间线数据完整性
时间线 SHALL 仅使用 Issue 已有的计划开始/截止日期字段，不引入独立排期表；导出的时间线数据与页面展示一致。

#### Scenario: 修改日期即时反映
- **WHEN** 用户将 NRM-3 的截止日期延后一周并刷新路线图
- **THEN** 条带长度与位置随之更新
