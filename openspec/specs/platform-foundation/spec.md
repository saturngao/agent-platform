# Platform Foundation Specification

## Purpose

定义 Agent Platform 所有业务能力共享的基础设施契约：统一响应与分页格式、鉴权令牌的传递方式、审计字段与逻辑删除约定，以及部署形态和当前已知的实现边界。这些契约被各业务能力共同依赖，是后续升级改造时必须保持或显式变更的基线。

## Requirements

### Requirement: 统一响应结构

后端所有 HTTP 接口 MUST 以 `{ code, msg, data }` 结构返回业务结果，`code=200` 表示成功，`401` 表示未登录，`403` 表示无权限，`500` 表示失败。

#### Scenario: 业务成功

- **WHEN** 任一接口正常完成处理
- **THEN** 响应体包含 code、msg、data 三个字段且 code 为 200

#### Scenario: 未登录访问受保护接口

- **WHEN** 未携带有效令牌的请求访问需鉴权接口
- **THEN** 返回 code 为 401 的 JSON 响应，不跳转登录页

#### Scenario: 业务异常

- **WHEN** 服务层抛出 BusinessException
- **THEN** 返回 code 为对应业务错误码、msg 描述原因的 JSON 响应

### Requirement: 统一分页约定

列表类接口 MUST 接受 `pageNum` 与 `pageSize` 入参；传 `0` 或负数表示不分页并返回全量；分页结果 MUST 包含 rows、total、pageNum、pageSize、totalPages。

#### Scenario: 分页查询

- **WHEN** 调用方传入正数 pageNum 与 pageSize
- **THEN** 仅返回该页记录并附带记录总数与总页数

#### Scenario: 不分页全量查询

- **WHEN** 调用方传入 pageNum 或 pageSize 为 0 或负数
- **THEN** 返回满足条件的全部记录

### Requirement: 令牌传递与前端会话

前端 MUST 通过 `Authorization: Bearer <token>` 请求头传递 JWT；令牌同时保存在 Cookie 与 localStorage；收到 401 时 MUST 清除本地凭证并跳转登录页。

#### Scenario: 已登录发起请求

- **WHEN** 本地存在 Admin-Token 且用户调用任意业务接口
- **THEN** 请求头携带 Bearer 令牌

#### Scenario: 令牌失效

- **WHEN** 接口返回 401
- **THEN** 前端清除 Cookie 与 localStorage 中的令牌及用户态，跳转 /login 并保留 redirect 参数

### Requirement: 审计字段与逻辑删除

业务实体 MUST 由框架自动填充创建人、创建时间、更新人与更新时间；删除操作 MUST 采用逻辑删除，标记值 0 表示正常、2 表示已删除。

#### Scenario: 新增实体

- **WHEN** 服务层持久化一条新实体
- **THEN** 创建人、创建时间、更新人、更新时间被自动写入

#### Scenario: 删除实体

- **WHEN** 调用方执行删除操作
- **THEN** 记录仍保留在表中且删除标记变为 2，常规查询不再返回该记录

### Requirement: 本地文件存储

上传文件、知识库原文与技能文件 MUST 存储在运行主机的本地磁盘目录中，不依赖对象存储或外部文件服务。

#### Scenario: 上传知识库文档

- **WHEN** 用户上传文档到知识库
- **THEN** 原文件写入本地 `data/knowledge/<base_code>/` 目录，元数据写入数据库

#### Scenario: 导入技能目录

- **WHEN** 用户以目录或 ZIP 形式导入技能
- **THEN** 技能文件解压或复制到本地 `data/skills/<skill_code>/` 目录

### Requirement: 已知实现边界

当前基线 MUST 保持以下已声明的边界，除非通过变更显式修改：健康检查端点 `/api/health` 与 `/api/ping` 已放行但无实现；验证码接口 `/api/auth/captcha` 为空实现；模型限流与上下文窗口字段未执行；脚本执行默认开启但受权限与路径校验约束。

#### Scenario: 请求健康检查

- **WHEN** 调用方请求 `/api/health`
- **THEN** 请求被安全框架放行但不存在对应处理器

#### Scenario: 模型限流配置

- **WHEN** 在模型实例上配置限流或上下文窗口字段
- **THEN** 调用链路不依据该字段拦截或截断请求
