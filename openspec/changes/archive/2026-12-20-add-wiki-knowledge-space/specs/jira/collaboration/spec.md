# Spec Delta

## ADDED Requirements

### Requirement: Issue 关联知识空间入口
当 Issue 所属项目已被某个知识空间关联时，Issue 详情 SHALL 展示"相关文档"入口，点击跳转到该空间；入口 MUST 仅对拥有该空间读权限的用户可见。项目未被关联时详情页不（MUST NOT）展示该入口。

#### Scenario: 项目已关联空间
- **WHEN** 用户打开项目 NRM 的 Issue NRM-1 详情，且 NRM 已被 PUBLIC 空间 DEV 关联
- **THEN** 详情页显示"相关文档：DEV"，点击跳转到空间 DEV

#### Scenario: 无空间读权限时不展示
- **WHEN** 非成员用户打开 NRM-1 详情，且 NRM 被关联到 PRIVATE 空间
- **THEN** 详情页不显示"相关文档"入口

#### Scenario: 项目未关联空间
- **WHEN** 用户打开项目 ABC 的 Issue 详情，且 ABC 未被任何空间关联
- **THEN** 详情页不显示"相关文档"入口
