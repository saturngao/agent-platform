# jira/work-integration 增量规范

## Purpose

定义 JIRA 模块与平台既有工作管理（work_task/work_log）、AI 总结的桥接行为，以及 JIRA 菜单、按钮权限与授权方式的接入约定。

## ADDED Requirements

### Requirement: Issue 关联工作任务
Issue SHALL 可选关联一个既有工作任务（work_task）：关联后详情页展示任务摘要（标题、状态、负责人）与跳转入口；关联为单向引用，不（MUST NOT）同步字段或状态；一个 Issue 同时最多关联一个任务。

#### Scenario: 关联工作任务
- **WHEN** 用户为 NRM-1 关联任务"修复登录缺陷"（work_task）
- **THEN** 详情页显示该任务的状态摘要并可跳转

#### Scenario: 单关联上限
- **WHEN** NRM-1 已关联一个任务，用户再关联第二个
- **THEN** 系统返回业务错误"每个 Issue 只能关联一个工作任务"

### Requirement: 工时同步工作日志
工时登记同步 `jira/time-tracking` 已定义；本能力补充约束：生成的工作日志必须（MUST）能被既有 AI 总结按时间范围与人员聚合，且日志内容带 JIRA Issue 编号以便追溯。

#### Scenario: AI 总结纳入 JIRA 工时
- **WHEN** 用户本周在 JIRA 登记 10h 并同步为工作日志，随后生成 AI 周总结
- **THEN** 总结的源数据包含该 10h 与 Issue 编号

### Requirement: 菜单接入
JIRA 模块 MUST 通过独立 SQL 脚本（jira-module.sql）注册目录（/jira）、各功能菜单与按钮权限，脚本幂等可重复执行；菜单与组件路径遵循平台动态路由约定（`jira/<页面>/index`）。

#### Scenario: 执行脚本后菜单可见
- **WHEN** 管理员在空库执行 schema.sql、init-permissions.sql 与 jira-module.sql 后以超管登录
- **THEN** 侧边栏出现 JIRA 目录及其全部菜单

#### Scenario: 脚本可重复执行
- **WHEN** jira-module.sql 被第二次执行
- **THEN** 不产生重复菜单或授权记录

### Requirement: 按钮权限标识
JIRA 写操作 MUST 使用 `@PreAuthorize("@permissionChecker.has('jira:<对象>:<动作>')")` 校验；权限标识与 sys_menu 按钮记录一一对应；超管自动放行，其他角色按（SHALL）授权结果判定。

#### Scenario: 未授权角色被拒
- **WHEN** 普通员工角色未被授予 `jira:issue:add`，该用户创建 Issue
- **THEN** 返回 403 权限错误

### Requirement: 权限初始化与恢复
jira-module.sql MUST 仅向超管角色授权 JIRA 权限；因 init-permissions.sql 重跑会清除 `menu_id >= 1000` 的按钮授权，脚本须（SHALL）可独立重执行以恢复 JIRA 权限；此注意事项写入 README 部署说明。

#### Scenario: 重跑权限脚本后恢复
- **WHEN** 管理员重跑 init-permissions.sql 后再执行 jira-module.sql
- **THEN** JIRA 菜单与按钮权限恢复，超管功能正常

### Requirement: work 模块零侵入
JIRA 模块 MUST NOT 修改 work_task、work_log 的表结构、既有接口路径与响应结构；桥接仅通过新增外键式引用列与新增日志记录实现；现有工作管理页面行为不变。

#### Scenario: 既有接口回归不受影响
- **WHEN** JIRA 模块部署后调用既有 /api/work/task 列表接口
- **THEN** 响应结构与字段与部署前一致
