# jira/project-and-issues 增量规范

## Purpose

定义 JIRA 项目、项目成员角色与 Issue（史诗、故事、任务、缺陷、子任务）的生命周期与组织结构（标签、组件、Issue 关联、批量操作），并约束项目级的数据可见性与基础接口行为。

## ADDED Requirements

### Requirement: 项目创建与维护
系统 SHALL 提供项目的创建、编辑、启用/停用与归档。项目必须（MUST）包含名称、唯一键、描述、负责人与项目类型（软件/业务/通用）；编辑操作需 `jira:project:edit` 权限。

#### Scenario: 创建项目成功
- **WHEN** 具备 `jira:project:add` 权限的用户提交名称"新零售中台"、键 NRM、类型"软件"
- **THEN** 系统创建项目并返回项目 ID，新项目默认为启用状态

#### Scenario: 无权限创建项目
- **WHEN** 未被授予 `jira:project:add` 的登录用户提交创建请求
- **THEN** 系统返回 403，且不创建任何项目

### Requirement: 项目键唯一
项目键 MUST 全局唯一（大小写不敏感），仅允许字母与数字、长度 2-10；创建与更新时重复的键必须（MUST）被拒绝并返回业务错误。

#### Scenario: 键冲突被拒绝
- **WHEN** 用户创建键为 `NRM` 的项目，而键 `nrm` 已存在
- **THEN** 系统返回业务错误"项目键已存在"，不创建项目

### Requirement: 项目归档
已归档项目 MUST 变为只读：禁止创建、编辑、转迁其 Issue，但列表、详情与报表仍可查询。归档与恢复需 `jira:project:edit` 权限。

#### Scenario: 归档项目后禁止新增 Issue
- **WHEN** 项目已归档，用户对其创建 Issue
- **THEN** 系统返回业务错误"项目已归档"，Issue 不被创建

### Requirement: 项目成员与角色
系统 SHALL 维护项目成员列表，角色分为项目管理员、普通成员、访客（只读）。项目管理员可（MAY）在项目内增删成员与调整角色；项目外用户不可（MUST NOT）访问该项目数据（超管除外）。

#### Scenario: 添加项目成员
- **WHEN** 项目管理员将用户"lisi"以"普通成员"角色加入项目
- **THEN** lisi 出现在成员列表并可见项目全部 Issue

#### Scenario: 移除成员后不可见
- **WHEN** lisi 被移出项目后访问该项目 Issue 列表
- **THEN** 系统返回权限错误，列表不含该项目数据

### Requirement: 项目数据权限
Issue 的查询与统计 MUST 按登录用户过滤：超管可见全部；项目管理员与成员可见所属项目；非成员仅可见被指派给自己的 Issue（若同时被指派）。过滤由服务端强制执行。

#### Scenario: 非成员被指派人可见自己的 Issue
- **WHEN** 非项目成员的用户查询列表，且其被指派了该项目某 Issue
- **THEN** 列表仅返回被指派给该用户的 Issue

### Requirement: Issue 类型定义
系统 SHALL 支持项目级 Issue 类型（默认：故事、任务、缺陷、史诗），每个类型含名称、图标、颜色与是否启用子任务。类型可（MAY）在项目内新增与停用；停用类型不影响既有 Issue。

#### Scenario: 停用类型后不可用于新建
- **WHEN** "任务"类型被停用，用户在创建 Issue 时查看类型下拉
- **THEN** 下拉不含"任务"，既有"任务"类型的 Issue 仍正常展示

### Requirement: Issue 创建
系统 SHALL 提供 Issue 创建，必须（MUST）包含项目、类型、标题、经办人（可空）；标题长度 1-200。创建成功必须（MUST）返回可追溯的编号。创建需 `jira:issue:add` 权限。

#### Scenario: 标题为空被拒绝
- **WHEN** 用户提交标题为空字符串的 Issue
- **THEN** 系统返回参数校验错误，Issue 不被创建

### Requirement: Issue 编号生成
每个 Issue MUST 拥有形如 `<项目键>-<序号>` 的全局唯一编号；序号在项目内从 1 连续递增，并发创建时不得（MUST NOT）出现重复或回退。系统对外以编号为主要标识。

#### Scenario: 连续编号
- **WHEN** 项目 NRM 依次创建两个 Issue
- **THEN** 编号分别为 NRM-1 与 NRM-2

### Requirement: Issue 编辑
Issue 的标题、描述、经办人、优先级、标签、组件、父级、计划开始/截止日期 SHALL 可编辑；编辑成功后更新时间被记录；编辑需 `jira:issue:edit` 权限。

#### Scenario: 编辑经办人
- **WHEN** 具备权限的用户将 NRM-2 的经办人改为 lisi
- **THEN** 再次查询该 Issue 时经办人为 lisi，且更新时间变化

### Requirement: Issue 删除
删除 Issue MUST 为逻辑删除，且级联逻辑删除其子任务；已删除 Issue 在列表、搜索、看板与报表中不可见。删除需 `jira:issue:remove` 权限。

#### Scenario: 删除父级级联子任务
- **WHEN** 用户删除拥有两个子任务的 NRM-1
- **THEN** 两个子任务同时从各视图消失

### Requirement: Epic 管理
史诗（Epic）MUST 含名称、颜色、所属项目，可作为 Issue 的父级分组；Issue 挂到 Epic 后在看板与路线图中按 Epic 分组展示。

#### Scenario: 创建 Epic 并挂载 Issue
- **WHEN** 用户创建 Epic"支付域"并将 NRM-3 挂载其下
- **THEN** NRM-3 详情显示 Epic"支付域"，Epic 视图统计包含 NRM-3

### Requirement: 子任务
具备子任务的 Issue SHALL 可添加子任务；子任务深度不超过 2 层（Epic → Issue → 子任务）；父 Issue 的进度必须（MUST）按子任务完成比例自动计算并可刷新。

#### Scenario: 三层结构被拒绝
- **WHEN** 用户尝试为子任务再添加子任务
- **THEN** 系统返回业务错误"超出允许的任务层级"

### Requirement: 标签管理
标签 SHALL 在项目内维护（名称唯一），Issue 可挂多个标签；标签删除后从所有 Issue 移除，Issue 本身不受影响。

#### Scenario: 标签去重
- **WHEN** 用户为 NRM-3 重复添加标签"后端"
- **THEN** 标签仅保留一份

### Requirement: 组件管理
组件 SHALL 在项目内维护，含名称、描述、默认经办人；Issue 可归属组件；组件经办人可为空，不为空时创建 Issue 未指定经办人则按（SHALL）默认经办人填入。

#### Scenario: 按组件默认经办人指派
- **WHEN** Issue 归属组件"网关"（默认经办人 zhangwei）且未指定经办人
- **THEN** 创建后经办人为 zhangwei

### Requirement: Issue 关联
Issue 之间 SHALL 建立有向关联（阻塞、重复、关联）；"阻塞"关联在详情页双向展示（A 阻塞 B 时，B 显示被 A 阻塞）；同一对 Issue 重复建立同类型关联 MUST 被拒绝。

#### Scenario: 阻塞关联双向展示
- **WHEN** 用户为 NRM-1 添加"阻塞 NRM-2"
- **THEN** NRM-2 详情的关联区显示"被 NRM-1 阻塞"

### Requirement: 批量操作
系统 SHALL 支持对多个 Issue 批量执行编辑字段、转迁状态、移动到其他 Sprint/看板列与删除；任一条目失败时必须（MUST）整体回滚并报告失败原因。

#### Scenario: 批量转迁部分失败
- **WHEN** 用户批量将 NRM-1、NRM-2 转为"进行中"，而 NRM-2 的转迁被规则禁止
- **THEN** 两个 Issue 状态均不变，返回失败详情"NRM-2 不允许该转迁"

### Requirement: 富文本描述
Issue 描述 SHALL 支持 Markdown 输入与渲染（复用平台既有 markdown 渲染能力），纯文本保真存储；渲染时不执行描述中的任何 HTML 脚本。

#### Scenario: 描述含脚本的渲染
- **WHEN** 描述包含 `<script>alert(1)</script>` 的 Markdown
- **THEN** 渲染结果不执行该脚本
