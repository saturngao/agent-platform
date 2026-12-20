# spaces Specification

## Purpose

定义知识空间的创建与维护、唯一键约束、PUBLIC/PRIVATE 可见性、空间成员角色（管理员/成员/访客）的访问控制，以及空间与 JIRA 项目的可选关联行为。

## Requirements

### Requirement: 空间创建与维护
系统 SHALL 提供知识空间的创建、编辑与删除。空间 MUST 包含名称、唯一键与描述；可见性、图标、关联 JIRA 项目为可选项。创建需 `wiki:space:add` 权限，编辑需 `wiki:space:edit` 权限。

#### Scenario: 创建空间
- **WHEN** 具备 `wiki:space:add` 权限的用户提交名称"研发知识库"、键 `DEV`、可见性 PRIVATE
- **THEN** 空间创建成功，创建者自动成为该空间的管理员成员

#### Scenario: 编辑空间信息
- **WHEN** 空间管理员将描述从空改为"研发中心文档"
- **THEN** 再次打开空间设置时显示新的描述，且更新时间被刷新

### Requirement: 空间键唯一
空间键 MUST 全局唯一（大小写不敏感），仅允许字母与数字、长度 2-16；重复或格式非法的键 MUST 被拒绝并返回业务错误。

#### Scenario: 键重复被拒绝
- **WHEN** 已存在键为 `DEV` 的空间，另一用户尝试创建键为 `dev` 的空间
- **THEN** 系统返回"空间键已存在"的业务错误，不创建新空间

#### Scenario: 键格式校验
- **WHEN** 用户提交键 `my space!`
- **THEN** 系统返回格式错误，提示仅允许字母数字且长度 2-16

### Requirement: 空间删除
删除空间 SHALL 为逻辑删除，并级联逻辑删除其全部页面、版本与附件记录；已删除空间及其页面在列表、搜索与详情中不可见。删除需 `wiki:space:remove` 权限且操作者 MUST 为空间管理员或超级管理员。

#### Scenario: 级联删除
- **WHEN** 空间管理员删除含有 3 个页面的空间
- **THEN** 空间与其 3 个页面均不再出现在任何查询结果中

### Requirement: 空间可见性
空间 SHALL 具备可见性属性：`PUBLIC` 表示所有登录用户可读、仅成员可写；`PRIVATE` 表示仅空间成员可读。可见性 MUST 由服务端在每次访问时强制执行，前端隐藏不作为安全边界。

#### Scenario: 非成员读取 PUBLIC 空间
- **WHEN** 非成员用户打开 PUBLIC 空间的页面
- **THEN** 页面正常展示，但编辑入口不可用

#### Scenario: 非成员读取 PRIVATE 空间被拒绝
- **WHEN** 非成员用户通过接口直接请求 PRIVATE 空间的页面
- **THEN** 系统返回无权访问的业务错误，不返回页面内容

### Requirement: 空间成员与角色
空间 SHALL 维护成员列表，角色分为空间管理员（ADMIN）、成员（MEMBER）、访客（GUEST）。管理员可（MAY）增删成员与调整角色；MEMBER 可读写页面；GUEST 只读。超级管理员 MUST 拥有所有空间的全部权限。

#### Scenario: 管理员添加成员
- **WHEN** 空间管理员将 lisi 添加为 MEMBER
- **THEN** lisi 出现在成员列表，并可在该空间创建与编辑页面

#### Scenario: 访客只读
- **WHEN** GUEST 角色的用户尝试保存页面修改
- **THEN** 系统返回无权编辑的业务错误，页面内容不变

#### Scenario: 访客被提升后可编辑
- **WHEN** 管理员将某 GUEST 改为 MEMBER，该用户随后修改页面
- **THEN** 修改成功并生成新的版本

### Requirement: 空间列表过滤
空间列表 MUST 按登录用户过滤：超级管理员可见全部；其他用户可见所有 PUBLIC 空间以及自己为成员的 PRIVATE 空间。

#### Scenario: 非成员看不到 PRIVATE 空间
- **WHEN** 用户 A 不是 PRIVATE 空间 X 的成员，打开空间列表
- **THEN** 列表中不包含空间 X

#### Scenario: PUBLIC 空间对全员可见
- **WHEN** 任意登录用户打开空间列表
- **THEN** 列表包含所有 PUBLIC 空间，无论其是否为成员

### Requirement: 关联 JIRA 项目
空间 SHALL 可选关联一个 JIRA 项目；一个 JIRA 项目 MUST 至多被一个空间关联。关联关系 MUST 仅在空间侧保存，不修改 JIRA 项目数据。

#### Scenario: 关联后可从空间查看项目
- **WHEN** 空间管理员将空间关联到 JIRA 项目 NRM
- **THEN** 空间设置页显示"NRM"，并提供跳转到该项目的链接

#### Scenario: 项目已被其他空间关联
- **WHEN** 空间 A 已关联项目 NRM，空间 B 尝试关联 NRM
- **THEN** 系统返回"该项目已被其他空间关联"的业务错误

#### Scenario: JIRA 项目删除后空间不受影响
- **WHEN** 被关联的 JIRA 项目被删除
- **THEN** 空间仍可正常访问，关联信息显示为空
