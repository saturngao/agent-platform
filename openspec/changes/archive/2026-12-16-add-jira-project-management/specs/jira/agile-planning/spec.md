# jira/agile-planning 增量规范

## Purpose

定义 Backlog 排序、Sprint 生命周期（规划、启动、关闭）、Scrum/Kanban 看板（列、泳道、快速筛选、每列数量上限）与卡片拖拽排序等敏捷规划行为。

## ADDED Requirements

### Requirement: Backlog 排序
Backlog 视图 SHALL 按持久化的排序列展示 Issue；用户拖拽卡片后系统必须（MUST）保存新顺序（rank），重新打开 Backlog 时顺序保持；相邻卡片的排序键间距不足时系统自动重整。

#### Scenario: 拖拽排序持久化
- **WHEN** 用户将 Backlog 中的 NRM-5 拖到 NRM-2 之前并刷新页面
- **THEN** NRM-5 仍位于 NRM-2 之前

### Requirement: Sprint 生命周期
Sprint SHALL 含名称、目标、起止日期与所属项目，支持创建、编辑、启动、关闭；启动时必须（MUST）填写起止日期，进行中的 Sprint 不允许（MUST NOT）再启动其他 Sprint（单活跃 Sprint 约束）。

#### Scenario: 启动无日期的 Sprint
- **WHEN** 用户启动未设置截止日期的 Sprint
- **THEN** 系统返回业务错误"请先设置起止日期"

#### Scenario: 同时启动第二个 Sprint
- **WHEN** 项目已有一个进行中的 Sprint，用户启动另一个
- **THEN** 系统返回业务错误"已有进行中的 Sprint"

### Requirement: Sprint 规划
用户 SHALL 可将 Backlog 的 Issue 移入/移出未启动或进行中的 Sprint（进行中移出需 `jira:sprint:edit`）；已关闭 Sprint 的 Issue 集合不可（MUST NOT）变更。

#### Scenario: 进行中的 Sprint 移入 Issue
- **WHEN** 具备权限的用户将 NRM-7 移入进行中的 Sprint
- **THEN** NRM-7 出现在该 Sprint 与其看板

### Requirement: Sprint 关闭
关闭 Sprint 时系统 SHALL 要求处理未完成 Issue：移回 Backlog 或移入指定 Sprint；处理完成后 Sprint 进入已关闭状态，其统计（燃尽、速度）固定不再变化。

#### Scenario: 关闭时未完成 Issue 移回 Backlog
- **WHEN** 用户关闭含 2 个未完成 Issue 的 Sprint 并选择"移回 Backlog"
- **THEN** 该 2 个 Issue 出现在 Backlog，Sprint 状态为已关闭

### Requirement: 看板列配置
看板 SHALL 按项目状态配置列（列与 Issue 状态一一映射），支持列的增删与排序、每列设置 WIP 数量上限；列内按 rank 排序；列配置变更不影响 Issue 本身。

#### Scenario: 设置 WIP 上限
- **WHEN** "进行中"列设置上限 3，用户拖第 4 张卡片入列
- **THEN** 系统允许放置但高亮告警该列已超限

### Requirement: 卡片跨列拖拽即转迁
用户 SHALL 在看板上跨列拖拽卡片完成状态转迁；转迁必须（MUST）经过 `jira/workflow-automation` 定义的规则校验，被禁止的转迁拒绝并回滚卡片位置；转迁成功后卡片留在目标列。

#### Scenario: 拖拽触发被禁止的转迁
- **WHEN** 规则禁止"待办 → 完成"直达，用户把 NRM-1 从待办列拖到完成列
- **THEN** 系统返回转迁被拒提示，NRM-1 仍在待办列

### Requirement: 泳道
看板 SHALL 支持按经办人、Epic、优先级或 Issue 类型分泳道展示；泳道内仍按列布局与 rank 排序；切换泳道方式不影响数据。

#### Scenario: 按经办人分泳道
- **WHEN** 用户选择"按经办人"泳道
- **THEN** 看板按经办人分组显示卡片，无人认领的卡片归入"未分配"泳道

### Requirement: 快速筛选
看板 SHALL 提供快速筛选（我的 Issue、仅缺陷、按标签、按 Epic）；筛选仅影响当前视图，不修改任何数据。

#### Scenario: 快速筛选我的 Issue
- **WHEN** 用户点击"只看我的"
- **THEN** 看板仅显示经办人为当前用户的卡片

### Requirement: Epic 面板
Epic 面板 SHALL 按 Epic 分组展示 Issue 并统计完成比例（已完成/总数）；未挂 Epic 的 Issue 归入"无 Epic"；面板可与看板联动过滤。

#### Scenario: Epic 完成度统计
- **WHEN** Epic"支付域"下 10 个 Issue 中 4 个已完成
- **THEN** 面板显示完成度 40%（4/10）

### Requirement: 看板排序
列内卡片 SHALL 拖拽调整顺序并持久化（rank 保存语义与 Backlog 一致）；排序不影响状态与字段，仅影响展示顺序。

#### Scenario: 列内排序持久化
- **WHEN** 用户在"进行中"列将 NRM-3 拖到首位后刷新
- **THEN** NRM-3 仍为该列首位
