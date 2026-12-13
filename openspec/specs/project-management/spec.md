# project-management Specification

## Purpose

为研发团队提供独立于现有工作管理的议题管理基线，使团队可以按项目组织 Epic、Story、Task 与缺陷，规划 Sprint，在 Backlog 与看板之间流转，并维护议题之间的关联关系。

## Requirements

### Requirement: 项目与成员管理

系统 MUST 支持创建、查询、更新项目以及维护项目成员；项目列表 MUST 只返回当前用户有权限查看的项目；无项目新增或编辑权限的用户 MUST 被拒绝写操作。

#### Scenario: 创建项目

- **WHEN** 具备项目新增权限的用户提交合法项目名称与项目标识
- **THEN** 系统创建项目并返回唯一项目标识

#### Scenario: 非成员查看项目

- **WHEN** 非项目成员请求查看该项目或其议题
- **THEN** 系统不返回该项目及其议题数据

#### Scenario: 无权限修改项目

- **WHEN** 无项目编辑权限的用户提交项目修改
- **THEN** 系统拒绝操作并说明权限不足

### Requirement: 议题层级与类型

系统 MUST 支持 EPIC、STORY、TASK、BUG 四类议题；STORY MUST 从属于 EPIC，TASK MUST 从属于 STORY；每个议题 MUST 获得项目内可读的唯一编号。

#### Scenario: 创建合法层级议题

- **WHEN** 用户在一个项目内依次创建 EPIC、其下 STORY、该 STORY 下 TASK
- **THEN** 系统保存三级父子关系并为每个议题分配项目内唯一编号

#### Scenario: 父议题类型不合法

- **WHEN** 用户提交没有 EPIC 父议题的 STORY 或没有 STORY 父议题的 TASK
- **THEN** 系统拒绝创建并提示父议题类型不合法

#### Scenario: 议题编号唯一

- **WHEN** 同一项目连续创建多个议题
- **THEN** 每个议题获得不同且不重复的项目内编号

### Requirement: 缺陷与需求区分

系统 MUST 在议题列表与详情中区分 BUG 与非 BUG 类型；BUG MUST 记录严重级别，STORY 与 TASK MUST 用于表达需求和实现工作且不要求严重级别。

#### Scenario: 创建缺陷

- **WHEN** 用户创建 BUG 并填写严重级别
- **THEN** 系统保存该议题并在列表中标记为缺陷类型

#### Scenario: 缺陷缺少严重级别

- **WHEN** 用户创建 BUG 但未填写严重级别
- **THEN** 系统拒绝创建并提示严重级别必填

#### Scenario: 按类型筛选

- **WHEN** 用户按 BUG 类型筛选项目议题
- **THEN** 系统只返回缺陷类型议题

### Requirement: Sprint 规划

系统 MUST 支持创建含名称和起止日期的 Sprint、向 Sprint 加入或移除议题、启动与完成 Sprint；完成 Sprint 时未完成的议题 MUST 返回 Backlog 且不改变其原状态。

#### Scenario: 创建 Sprint

- **WHEN** 用户提交合法的 Sprint 名称和起止日期
- **THEN** 系统创建 Sprint 并使其可被议题规划选择

#### Scenario: 日期区间不合法

- **WHEN** 用户提交的 Sprint 结束日期早于开始日期
- **THEN** 系统拒绝创建并提示日期区间错误

#### Scenario: 完成 Sprint 后处理未完成议题

- **WHEN** 用户完成一个仍含未完成议题的 Sprint
- **THEN** 未完成议题返回 Backlog 且保持原有状态

### Requirement: Backlog 排序

系统 MUST 支持展示项目 Backlog 中的议题，并按用户提交的顺序持久化排序；排序 MUST NOT 改变议题类型、父子关系或关联关系。

#### Scenario: 调整 Backlog 顺序

- **WHEN** 用户提交 Backlog 中议题的新顺序
- **THEN** 系统保存该顺序并在后续查询中按新顺序返回

#### Scenario: 排序不影响关联

- **WHEN** 用户调整带有关联关系的议题顺序
- **THEN** 原有关联关系和父子关系保持不变

### Requirement: 看板流转

系统 MUST 支持按 TODO、IN_PROGRESS、IN_REVIEW、DONE 四列展示议题，并允许具备编辑权限的用户移动议题；移动 MUST 同步更新议题状态，使看板与列表查询一致。

#### Scenario: 移动议题到新列

- **WHEN** 具备编辑权限的用户将议题从 TODO 移动到 IN_PROGRESS
- **THEN** 系统更新议题状态并在看板和列表中显示 IN_PROGRESS

#### Scenario: 目标列不存在

- **WHEN** 用户将议题移动到未定义的看板列
- **THEN** 系统拒绝移动并提示状态值不合法

### Requirement: 议题关联

系统 MUST 支持 blocks、relates、duplicates 三种议题关联；同一对议题的同一关联类型 MUST NOT 重复；自关联 MUST 被拒绝；blocks 关联 MUST NOT 形成闭环。

#### Scenario: 创建关联

- **WHEN** 用户为两个不同议题创建 relates 关联
- **THEN** 系统保存该关联并可在议题详情中查询到

#### Scenario: 重复关联

- **WHEN** 用户为同一对议题重复创建相同类型的关联
- **THEN** 系统拒绝重复创建

#### Scenario: 自关联

- **WHEN** 用户尝试将议题关联到自身
- **THEN** 系统拒绝该关联

#### Scenario: 阻塞关联闭环

- **WHEN** 新建的 blocks 关联会形成闭环
- **THEN** 系统拒绝该关联并提示存在循环依赖

### Requirement: 查询与边界隔离

系统 MUST 支持按项目、议题类型、状态、负责人和 Sprint 过滤议题；现有工作管理任务、日志与总结数据 MUST NOT 被本能力修改、迁移或作为议题来源。

#### Scenario: 组合筛选议题

- **WHEN** 用户按项目、类型、状态、负责人和 Sprint 提交筛选条件
- **THEN** 系统返回同时满足全部条件的议题

#### Scenario: 现有工作数据保持不变

- **WHEN** 用户创建、修改或移动项目管理议题
- **THEN** 现有工作管理任务、日志与总结数据不被修改或迁移
