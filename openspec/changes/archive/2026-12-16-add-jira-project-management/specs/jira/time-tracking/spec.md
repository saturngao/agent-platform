# jira/time-tracking 增量规范

## Purpose

定义 Issue 的预估工时、工时登记、剩余工时维护、工时报表，以及与平台既有工作日志（work_log）的单向同步行为。

## ADDED Requirements

### Requirement: 预估工时
Issue SHALL 支持填写预估工时（小时，支持 0.5 步进）；预估为可选字段；修改预估写（MUST）入变更历史。

#### Scenario: 设置预估工时
- **WHEN** 用户为 NRM-1 设置预估 8 小时
- **THEN** 详情显示"预估 8h"，历史记录该变更

### Requirement: 工时登记
用户 SHALL 可对 Issue 登记工时：每条含日期、耗时（小时）、工作说明与登记人；同日可登记多条；编辑与删除需 `jira:worklog:edit`、`jira:worklog:remove` 权限，删除为逻辑删除。

#### Scenario: 登记工时
- **WHEN** 用户为 NRM-1 登记今日 2 小时"修复空指针"
- **THEN** 工时列表出现该记录，Issue 汇总工时 +2h

### Requirement: 剩余工时
Issue SHALL 维护剩余工时：登记工时时用户必须（MUST）同时确认或调整剩余工时（默认自动减去本次耗时，下限 0）；剩余工时独立于预估但详情并列展示。

#### Scenario: 自动扣减剩余工时
- **WHEN** 剩余 5h，用户登记 2h 且未手动调整
- **THEN** 登记后剩余工时为 3h

### Requirement: 工时汇总
系统 MUST 提供工时汇总口径：Issue 级汇总 = 全部有效登记之和；Sprint/项目/人维度按（SHALL）归属 Issue 聚合；被删除的登记不计入。

#### Scenario: 按经办人聚合
- **WHEN** lisi 名下 Issue 的登记合计 16h
- **THEN** 工时报表中 lisi 的本期登记工时为 16h

### Requirement: 工时报表
工时报表 SHALL 支持按项目、Sprint、人员、日期范围过滤，输出登记明细与汇总（总工时、按天分布）；可导出（导出行为由 `jira/reporting` 统一定义）。

#### Scenario: 按时间范围查询
- **WHEN** 用户查询本月 NRM 项目的工时
- **THEN** 报表仅含本月、该项目的登记记录与汇总

### Requirement: 同步工作日志
在 JIRA 登记工时且系统开启同步开关时，系统 MUST 以单向方式生成一条工作日志记录（含日期、工时、说明、登记人、关联任务），供既有 AI 总结消费；JIRA 侧修改或删除登记时不（MUST NOT）反向改动已生成的工作日志，仅在下次同步时生成增量记录。

#### Scenario: 登记即同步
- **WHEN** 同步开关开启，用户为 NRM-1 登记 2h
- **THEN** 系统生成一条 2h 的工作日志，AI 总结的时间范围内可被聚合

#### Scenario: 修改登记不反向改日志
- **WHEN** 用户将已同步的 2h 登记改为 3h
- **THEN** 既有工作日志保持 2h 不变，变更差额按新登记处理

### Requirement: 同步开关
工作日志同步 MUST 提供系统级开关（默认关闭，经系统参数配置）；关闭期间产生的登记不（MUST NOT）在开启后被自动补同步，避免历史数据重复。

#### Scenario: 关闭期间不补同步
- **WHEN** 同步开关关闭期间登记 5 条工时后开启开关
- **THEN** 此前 5 条不自动生成工作日志，仅新登记触发同步
