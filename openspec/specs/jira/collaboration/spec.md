# collaboration Specification

## Purpose

定义 JIRA Issue 的评论与 @提及、附件上传下载、关注者机制以及站内/邮件通知的行为与约束。

## Requirements

### Requirement: 评论管理
用户 SHALL 对 Issue 添加、编辑与删除评论；评论内容支持 Markdown 渲染（禁执行脚本）；编辑会标注"已编辑"；删除为逻辑删除，列表不再展示。

#### Scenario: 添加评论
- **WHEN** 具备 `jira:comment:add` 权限的用户对 NRM-1 提交评论"已复现"
- **THEN** 评论出现在详情区，含作者与时间

#### Scenario: 编辑评论留痕
- **WHEN** 用户修改自己的评论
- **THEN** 评论内容更新并显示"已编辑"标记

### Requirement: @提及与通知联动
评论中的 `@用户名` SHALL 在保存时解析为对平台用户的提及并生成对应通知；提及不存在的用户时按（MAY）原文保留且不产生通知。

#### Scenario: 评论提及触发通知
- **WHEN** 评论包含 `@lisi`
- **THEN** lisi 收到一条含评论摘要与 Issue 编号的站内通知

### Requirement: 附件上传
Issue SHALL 支持附件上传：单文件不超过 60MB、单次请求合计不超过 120MB（与平台全局限制一致）；文件按业务目录存储，数据库仅存元数据（文件名、存储路径、大小、类型、上传人、上传时间、所属 Issue）。

#### Scenario: 超过单文件限制
- **WHEN** 用户上传 70MB 的压缩包
- **THEN** 系统返回上传失败并说明大小限制

#### Scenario: 上传成功可下载
- **WHEN** 用户为 NRM-1 上传 `设计稿.png`
- **THEN** 附件列表出现该文件，点击可下载到原文件

### Requirement: 附件删除与安全
附件删除 SHALL 为逻辑删除并需 `jira:attachment:remove` 权限；下载走登录态；文件名保留原名，存储名使用服务端生成值避免路径冲突与目录穿越。

#### Scenario: 目录穿越被防御
- **WHEN** 恶意请求携带文件名 `../../etc/passwd`
- **THEN** 系统不落盘该路径，按服务端生成的安全存储名处理

### Requirement: 关注者
用户 SHALL 可关注/取关任意可见 Issue；报告人与经办人变更时自动按（SHALL）成为关注者；关注者列表在详情可见（受数据权限约束）。

#### Scenario: 被指派自动关注
- **WHEN** NRM-1 的经办人被设置为 lisi
- **THEN** lisi 自动出现在 NRM-1 的关注者列表

### Requirement: 通知事件
系统 SHALL 在以下事件产生通知：Issue 被指派/转迁、收到评论、被 @提及、Sprint 启动与关闭、Issue 逾期（截止日到达且未完成，按天提醒一次）；通知对象为关注者及事件直接相关人。

#### Scenario: 转迁通知关注者
- **WHEN** NRM-1 从待办转迁为进行中
- **THEN** 全部关注者收到转迁通知

### Requirement: 站内通知
通知 SHALL 有列表与未读计数；单条可标记已读，支持全部已读；保留最近 N 天（默认 90）后可（MAY）由清理策略归档删除。

#### Scenario: 未读计数
- **WHEN** 用户收到 3 条新通知
- **THEN** 导航处未读计数为 3，阅读后归零

### Requirement: 邮件通知
系统 SHALL 支持事件邮件通知：具备邮箱的关注者在事件发生时收到邮件（复用平台 SMTP 配置）；邮件开关按事件类型在个人偏好中设置，默认仅"@提及与指派"开启；发送失败不影响站内通知。

#### Scenario: 关闭邮件偏好
- **WHEN** 用户在偏好中关闭"转迁"邮件通知，其关注的 Issue 被转迁
- **THEN** 该用户不收到转迁邮件，但站内通知正常

### Requirement: 通知频率约束
同一事件对同一用户 MUST 去重：一次批量转迁 20 个 Issue 仅生成聚合通知（含 Issue 编号列表摘要），不逐条发送 20 条。

#### Scenario: 批量操作聚合通知
- **WHEN** 用户批量转迁 20 个 Issue 且 lisi 关注其中 5 个
- **THEN** lisi 收到 1 条聚合通知，列出涉及的 5 个编号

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
