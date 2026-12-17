# jira/search-and-filters 增量规范

## Purpose

定义 JIRA Issue 的 JQL 风格查询语言、排序、保存与共享的筛选器以及快速搜索行为，包括语法校验、防注入与结果分页等外部可观测约束。

## ADDED Requirements

### Requirement: JQL 查询语言
系统 SHALL 提供 JQL 风格查询：字段（编号、项目、类型、状态、经办人、报告人、优先级、标签、组件、Epic、Sprint、版本、创建/更新时间、自定义字段）、运算符（=、!=、>、<、>=、<=、in、not in、~、is empty、is not empty）、组合（AND、OR、括号分组）与 `ORDER BY` 排序。

#### Scenario: 组合条件查询
- **WHEN** 用户执行 `project = NRM AND status in (待办, 进行中) ORDER BY priority DESC`
- **THEN** 返回 NRM 项目中状态为待办或进行中的 Issue，按优先级降序排列

#### Scenario: 未知字段报错
- **WHEN** 用户执行 `foo = 1`
- **THEN** 系统返回业务错误并指出"foo"不是可查询字段，不返回任何结果

### Requirement: JQL 语法校验
非法 JQL（括号不闭合、运算符缺失、引号不匹配）MUST 返回 400 业务错误并定位错误片段；系统不得（MUST NOT）将用户输入直接拼接进 SQL，字段与运算符必须走白名单。

#### Scenario: 括号不闭合
- **WHEN** 用户执行 `project = NRM AND (status = 待办`
- **THEN** 系统返回"JQL 语法错误：括号不匹配"

### Requirement: 空结果与语义
`is empty` SHALL 匹配字段为空（null 或空串）的 Issue；多值字段（标签、多选自定义字段）的 `=` 与 `in` 为"包含任一值"语义。

#### Scenario: 标签包含语义
- **WHEN** Issue 标签为 [后端, 紧急]，用户执行 `标签 = 后端`
- **THEN** 该 Issue 出现在结果中

### Requirement: 保存筛选器
用户 SHALL 可将 JQL 保存为命名筛选器（个人或共享）；共享筛选器对全部用户可见可用；创建与删除需 `jira:filter:add`、`jira:filter:remove` 权限；编辑仅限创建者与项目管理员。

#### Scenario: 保存个人筛选器
- **WHEN** 用户将 JQL 保存为"我的待办"（个人）
- **THEN** 其他用户的筛选器列表不出现"我的待办"

#### Scenario: 保存共享筛选器
- **WHEN** 用户将 JQL 保存为共享筛选器"本迭代阻塞项"
- **THEN** 任意项目成员可在筛选器下拉中看到并执行它

### Requirement: 快速搜索
系统 SHALL 提供快速搜索：按编号精确匹配、按标题与标签模糊匹配，无需书写 JQL；结果按相关度（编号精确 > 标题 > 标签）排序并遵守数据权限。

#### Scenario: 按编号快速定位
- **WHEN** 用户输入 `NRM-12`
- **THEN** 结果第一条为编号 NRM-12 的 Issue

### Requirement: 查询结果分页
搜索与筛选结果 SHALL 支持分页（pageNum/pageSize），pageSize 上限与平台一致（500）；传 0 或负数时按（MAY）全量返回，遵循平台分页约定。

#### Scenario: 翻页
- **WHEN** 匹配 25 条，用户请求 pageNum=2、pageSize=10
- **THEN** 返回第 11-20 条，total=25，totalPages=3

### Requirement: 结果导出触发
搜索结果 SHALL 支持"导出当前筛选"入口，导出内容与当前查询一致（导出格式行为由 `jira/reporting` 能力定义）。

#### Scenario: 从筛选导出
- **WHEN** 用户在保存筛选器结果页点击导出
- **THEN** 导出文件内容与该筛选当前查询结果一致
