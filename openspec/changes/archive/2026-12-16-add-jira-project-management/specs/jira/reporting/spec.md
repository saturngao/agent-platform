# jira/reporting 增量规范

## Purpose

定义 JIRA 项目仪表盘、Sprint 燃尽图、速度图、累计流图等度量图表，以及 Issue 数据的导入导出行为。

## ADDED Requirements

### Requirement: 项目仪表盘
项目仪表盘 SHALL 展示：Issue 总量与按状态类别分布（环形图）、按经办人分布（条形图）、按优先级分布、本周期新增/完成趋势（折线图）；数据范围遵守项目数据权限。

#### Scenario: 状态分布
- **WHEN** NRM 项目有待办 10、进行中 5、完成 8 条 Issue
- **THEN** 环形图按类别显示 10/5/8，中心显示总数 23

### Requirement: 燃尽图
每个活跃或已关闭的 Sprint SHALL 提供燃尽图：横轴为 Sprint 天（跳过非工作日可配置），纵轴为剩余工作量（按 Issue 数或预估工时合计切换）；曲线包含理想线与实际线；Sprint 关闭后图固定不变。

#### Scenario: 查看进行中 Sprint 燃尽图
- **WHEN** 用户打开进行中 Sprint 的燃尽图
- **THEN** 显示自启动日起的实际剩余线与理想燃尽线，当天数据为准

### Requirement: 速度图
速度图 SHALL 展示最近 N 个（默认 6）已关闭 Sprint 的完成量（Issue 数或预估工时），并给出平均速度；少于 2 个 Sprint 时显示占位提示。

#### Scenario: 平局速度
- **WHEN** 最近 3 个 Sprint 分别完成 21、19、22 点
- **THEN** 速度图显示三根柱与平均 20.7 点的参考线

### Requirement: 累计流图
项目 SHALL 提供累计流图：按日期累计各状态类别的 Issue 数量堆叠面积图；时间范围可选（近 30/90 天或自定义）；数据按当日末状态回放。

#### Scenario: 切换时间范围
- **WHEN** 用户从"近 30 天"切换到"近 90 天"
- **THEN** 面积图横轴扩展到 90 天，各层数据重算

### Requirement: Issue 导出
用户 SHALL 可将当前查询/筛选结果导出为 CSV：列含编号、标题、类型、状态、优先级、经办人、标签、Sprint、版本、创建时间等；文件编码为 UTF-8 with BOM（保证 Excel 中文不乱码）；导出遵守数据权限与 `jira:issue:export` 权限。

#### Scenario: 导出筛选结果
- **WHEN** 用户在"本迭代阻塞项"筛选结果页点击导出
- **THEN** 下载的 CSV 行数与筛选结果一致且中文正常显示

### Requirement: Issue 导入
系统 SHALL 支持 CSV 批量导入创建 Issue：提供模板下载；导入时逐行校验（项目存在、类型合法、经办人可解析），全部成功才落库，任一行失败则整批拒绝并按（MAY）返回逐行错误报告；导入上限单次 1000 行，需 `jira:issue:import` 权限。

#### Scenario: 整批失败回滚
- **WHEN** 导入 100 行中第 57 行的经办人不存在
- **THEN** 系统不创建任何 Issue，返回第 57 行的具体错误

### Requirement: 报表数据一致性
图表与导出 MUST 基于同一查询口径：被逻辑删除的 Issue、被删除的工时登记不计入任何图表与导出。

#### Scenario: 删除后图表刷新
- **WHEN** 一个进行中 Issue 被删除后刷新仪表盘
- **THEN** 总数与状态分布同步减少 1
