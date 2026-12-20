# api-channel Specification

## Purpose
定义开放 API 发布渠道：为已发布的工作流与智能体颁发 API 密钥，外部系统以密钥调用开放接口，
并具备有效期、限流与调用审计能力。

## Requirements
### Requirement: API key issuance
用户 SHALL 可为已发布的工作流或智能体生成 API 密钥；密钥以 `pat_` 前缀，只在生成时完整展示一次。

#### Scenario: Generate a key
- **WHEN** 用户为工作流 W 生成密钥
- **THEN** 系统返回完整密钥（仅此一次），并保存其哈希值；后续列表只显示前 8 位掩码

#### Scenario: Issue for unpublished target
- **WHEN** 用户为草稿状态的工作流生成密钥
- **THEN** 系统拒绝并提示只能为已发布对象生成密钥

### Requirement: API key scoping
每个密钥 SHALL 绑定唯一的目标对象（一个工作流或一个智能体），不能跨对象使用。

#### Scenario: Use key on another workflow
- **WHEN** 用工作流 W 的密钥调用工作流 V
- **THEN** 系统返回 403 并提示密钥无权访问该资源

### Requirement: API key revocation and expiry
密钥 SHALL 可吊销、可设置有效期；吊销或过期的密钥调用 SHALL 被拒绝。

#### Scenario: Revoke a key
- **WHEN** 用户吊销密钥 K
- **THEN** 用 K 发起的后续调用全部返回 401

#### Scenario: Expired key
- **WHEN** 当前时间超过密钥有效期
- **THEN** 调用返回 401 并提示密钥已过期

### Requirement: Open workflow endpoint
系统 SHALL 提供 `POST /api/open/v1/workflow/{defCode}/run`，鉴权方式为 `Authorization: Bearer pat_xxx`，
请求体为工作流入参，返回 `instanceId`、`status`、`output`、`costMs`。

#### Scenario: Successful run
- **WHEN** 以有效密钥调用已发布工作流 W，入参合法
- **THEN** 返回 200，`status` 为 `SUCCESS`，`output` 为工作流输出

#### Scenario: Workflow execution fails
- **WHEN** 工作流执行失败
- **THEN** 返回 200，`status` 为 `FAILED`，包含 `errorMsg`

#### Scenario: Invalid input
- **WHEN** 入参缺少必填项
- **THEN** 返回 400 并指出缺少的入参

### Requirement: Open agent endpoints
系统 SHALL 提供 `POST /api/open/v1/agent/{agentCode}/chat`（同步）与 `POST /api/open/v1/agent/{agentCode}/chat/stream`（SSE），
请求体包含 `message` 与可选 `conversationId`。

#### Scenario: Sync chat
- **WHEN** 以有效密钥调用同步对话接口
- **THEN** 返回 `conversationId`、`reply`、`usage`

#### Scenario: Stream chat
- **WHEN** 调用流式接口
- **THEN** 以 SSE 返回文本增量事件，最后返回结束事件

#### Scenario: Continue a conversation
- **WHEN** 请求携带此前返回的 `conversationId`
- **THEN** 新消息追加到该会话，回复携带相同 `conversationId`

### Requirement: Rate limiting
每个密钥 SHALL 可配置每分钟调用上限；超限调用 SHALL 返回 429。

#### Scenario: Exceed rate limit
- **WHEN** 密钥配置每分钟 60 次，一分钟内第 61 次调用
- **THEN** 返回 429 并提示调用频率超限

### Requirement: Call audit log
每次开放接口调用 SHALL 记录日志：密钥、目标对象、入参摘要、状态、耗时、错误信息与调用时间。

#### Scenario: Inspect call logs
- **WHEN** 用户查看某密钥的调用日志
- **THEN** 看到每次调用的时间、目标、状态码与耗时

### Requirement: Key management permission
生成、吊销密钥 SHALL 需要对应权限；无权限用户看不到密钥管理入口。

#### Scenario: User without permission
- **WHEN** 没有 `publish:apikey:add` 权限的用户尝试生成密钥
- **THEN** 系统返回 403
