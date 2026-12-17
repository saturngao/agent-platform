# Proposal

## Why

平台现有工作流与智能体模块停留在 MVP 阶段，无法支撑"用户自己创建、使用并发布 Agent"的低代码目标。
`WorkflowEngine` 只能单链路顺序执行（一个节点只走一条出边，无并行、循环、子流程）；`AgentExecutor` 只是转发给
`LlmExecutor` 而**不加载智能体定义**；智能体对话是"系统提示词 + 知识检索 + 历史"的单次 LLM 调用，不是自主规划循环；
工具调用靠提示词约定 ```tool 代码块解析，不是标准 function calling；发布只改 `status/version` 而**没有版本快照**，
发布后继续编辑会直接影响线上。Skill（SKILL.md + Python 脚本）与知识库模块已经成熟，但没有通过统一的"工具"抽象
暴露给智能体，也无法被编排成可复用能力。

现在是合适的时机：RBAC、模型中心、知识库、技能（含脚本）这些底座都已就绪，缺的是把它们串起来的执行模型与发布渠道；
继续在单链路引擎上打补丁，兼容成本只会越来越高。

## What Changes

### 工作流引擎重构
- 执行模型从"单链路"升级为图执行：并行分支（多出边同时推进）、汇合（多入边等待全部前驱完成后只执行一次）、
  循环节点（`loop`，支持 break 条件与最大迭代保护）、批处理（`loop` 的 forEach 模式，对数组逐项执行子图并聚合输出）
- 新增节点类型：`loop`（循环/批处理）、`subflow`（调用另一个已发布工作流快照）、`tool`（调用已注册工具）、
  `variable`（变量赋值/聚合）、`question`（暂停等待人工输入后恢复）、`script`（Python 脚本）
- 变量系统升级：新增 `{{nodeId.output.field}}` 命名空间引用（**兼容**旧的扁平 `{{var}}` 写法），新增变量树与引用选择器
- 节点级错误处理策略：`fail`（默认，中断流程）/ `skip`（跳过并输出 null）/ `fallbackValue`（输出默认值后继续）
- 节点超时与重试（次数、间隔）；HTTP 节点支持认证方式（Bearer / API Key Header / Basic）
- 版本快照：发布时把画布与配置冻结为不可变快照，运行时始终使用已发布快照；支持查看历史版本、回滚到指定版本
- 实例支持真实停止（引擎在节点边界检查取消标志并中断挂起调用）、异步执行（`runAsync` 落地）、执行事件流（SSE）

### 智能体升级
- 新增"工作流模式"智能体：用画布编排多步任务（多轮工具调用、分支、人工介入），与现有"单轮模式"并存
- 智能体真正可调用工具：`LlmClient` 新增 OpenAI 标准 `tools` 参数支持（function calling）；
  对不支持 function calling 的模型自动降级为提示词约定方式（**保留**现有 ```tool 代码块协议作为兜底）
- 工作流作为智能体工具：已发布工作流可作为工具被智能体调用（按 `input_schema` 校验入参，输出 `output_data`）
- 发布快照：发布时冻结模型、提示词、工具、知识库、技能配置，运行时使用快照
- 启用目前闲置的 `tools_json` 字段，承载结构化工具定义 `[{type, refId}]`；启用闲置的 `variables` 字段作为对话级变量定义
- 会话级变量存储 `agent_conversation.variables_json`，供工作流模式与提示词引用

### 工具体系
- 新增"工具/插件"注册中心 `tool_definition`，类型：`BUILTIN`（内置：知识库检索）、`WORKFLOW`（已发布工作流）、
  `SKILL_SCRIPT`（技能脚本）、`CUSTOM_HTTP`（声明式 HTTP 插件：URL/方法/参数映射/返回提取，支持从 OpenAPI 3.x 文档导入）
- 工具统一暴露 OpenAI function calling 的 JSON Schema 描述，供智能体与 `tool` 节点使用
- 工具按部门隔离、可启停，可被多个智能体/工作流复用

### 发布渠道
- **API 发布**：为已发布的工作流/智能体生成 API 密钥（`pat_` 前缀），外部系统以 `Authorization: Bearer pat_xxx` 调用
  `/api/open/v1/workflow/{defCode}/run`、`/api/open/v1/agent/{agentCode}/chat`（同步）与
  `/api/open/v1/agent/{agentCode}/chat/stream`（SSE）
- API 密钥管理：按业务对象生成/吊销/设置有效期与每分钟限流；记录开放接口调用日志
- **应用广场**：已发布的工作流与智能体出现在广场，登录用户可按分类浏览、搜索、收藏、直接使用（对话/运行）
- 发布审核开关 `platform.publish.audit-enabled`（默认关闭）：开启后发布需管理员审核
- 应用详情页：介绍、使用说明、作者、版本、使用统计（使用次数、最近使用时间、收藏数）

### 脚本沙箱轻量隔离
- `PythonScriptExecutor` 增加：`-I` 隔离模式启动、环境变量白名单、`sitecustomize.py` 审计钩子
  （禁止 `socket`/`subprocess`/`os.system`/`os.fork`/`os.exec`，可通过配置放行域名级出站白名单）、
  内存与 CPU 时间限额（POSIX `resource.setrlimit`，Windows Job Object）、全局并发上限与每用户并发配额、
  超时后递归终止子进程树（Windows Job Object / POSIX 进程组 kill）
- **BREAKING**：脚本默认禁止访问网络与创建子进程；需要联网的脚本须在配置中声明放行域名

### LLM 节点增强
- 结构化输出：LLM 节点支持 JSON Schema 约束输出（模型支持时走 `response_format`，否则走提示词约束 + 解析校验）
- 多模态输入：LLM 节点支持图片 URL 列表（传给支持视觉的模型），`llm_model` 新增 `support_vision` 标记

### 前端设计器整体重写
- 基于 Vue Flow 重写设计器：节点面板 / 画布 / 属性面板按节点类型拆分为独立组件，状态用 Pinia store 管理
- 新增能力：多选、框选、复制/粘贴、撤销/重做（命令栈）、快捷键、小地图、对齐吸附、节点搜索
- 变量引用选择器（树形展示上游节点输出）、条件分支可视化编辑器（替代手写表达式字符串）、试运行面板
  （单节点调试、从某节点开始运行、节点输入输出查看）
- 新增节点类型的属性面板与画布渲染（循环体容器、并行汇合标注、子流程展开、人工介入节点）

## Capabilities

项目 `openspec/specs/` 目前为空，本次全部为新能力，按业务域分层组织。

### New Capabilities
- `workflow/graph-engine`: 图执行引擎——并行/汇合/循环/批处理执行语义、节点错误处理策略、超时重试、取消与异步执行
- `workflow/node-library`: 节点库——全部节点类型（含新增 loop/subflow/tool/variable/question/script）的配置契约与执行行为
- `workflow/variable-system`: 变量系统——命名空间引用语法、变量树、与旧扁平写法的兼容规则
- `workflow/versioning`: 工作流版本快照——发布冻结、运行时使用快照、历史版本查看与回滚
- `agent/orchestration`: 智能体编排——单轮模式与工作流模式、自主规划循环、会话级变量、发布快照
- `agent/tool-calling`: 工具调用协议——标准 function calling 与提示词约定兜底的自动降级
- `tools/registry`: 工具注册中心——工具定义、类型、JSON Schema 暴露、部门隔离、OpenAPI 导入
- `publish/api-channel`: API 发布渠道——API 密钥、开放接口、限流、调用日志
- `publish/app-store`: 应用广场——浏览/搜索/收藏/使用、发布审核、应用详情与统计
- `runtime/script-sandbox`: 脚本沙箱——隔离模式、审计钩子、资源限额、并发配额、进程树终止

### Modified Capabilities
（无——项目尚无既有 spec）

## Impact

**后端（Spring Boot）**
- 重写：`workflow/engine/WorkflowEngine.java`（单链路 → 图执行器）、`WorkflowContext.java`（扁平变量 → 命名空间变量树）
- 修改：`workflow/engine/executor/*`（适配新上下文与错误策略）、`agent/service/impl/AgentServiceImpl.java`（引入 Agent 循环）、
  `llm/client/LlmClient.java`（新增 tools 参数、function calling 解析、多模态消息）、
  `skill/script/PythonScriptExecutor.java`（沙箱隔离）、`workflow/service/impl/WfDefinitionServiceImpl.java`（快照发布）
- 新增包：`workflow/snapshot`、`agent/runtime`、`tools`、`publish`、`workflow/question`
- 新增表：`wf_definition_version`、`agent_definition_version`、`tool_definition`、`api_key`、`api_call_log`、
  `app_favorite`、`wf_question`；修改表：`wf_node_run`（新增 `iteration`、`parent_run_id`、`retry_count`）、
  `wf_instance`（新增 `def_version`、`cancel_flag`）、`agent_conversation`（新增 `variables_json`、`mode`）、
  `agent_message`（新增 `tool_calls_json`、`tool_result_for`）、`llm_model`（新增 `support_tool`、`support_vision`）
- 数据库脚本：新增 `sql/lowcode-upgrade.sql`（幂等），README 同步更新

**前端（Vue 3）**
- 重写：`web/src/views/workflow/designer/index.vue`（1034 行单文件 → 拆分为 `designer/` 目录下多组件 + Pinia store）
- 修改：`agent/list`、`agent/chat`（工作流模式对话、工具调用过程展示）、`workflow/instance`（迭代/重试/事件流展示）、
  `llm/model`（新增 support_tool/support_vision 开关）
- 新增页面：工具/插件管理、API 密钥管理、应用广场、应用详情、发布审核、版本历史
- 新增 API 层：`api/tools.js`、`api/publish.js`、`api/store.js`；菜单与按钮权限 SQL

**依赖**
- 后端：新增 JSON Schema 校验依赖（`com.networkschema:json-schema-validator`，版本在 design 中确定）
- 前端：新增 `@vue-flow/minimap`；不引入重量级状态库，设计器状态用已有 Pinia

**兼容性**
- 旧画布 JSON 完全兼容：旧节点类型、旧 `{{var}}` 写法、旧 `branch_N` 连线方式在新引擎下行为不变
- 已有工作流发布时自动生成 v1 快照（以当前 `graph_json` 为准），无需用户重新发布
- ```tool 代码块协议保留，老智能体对话行为不变
- **BREAKING**：脚本默认禁止网络与子进程（见上文），升级后需在 `application.yml` 显式放行

**已知风险与后续**
- 图执行的并行分支在单实例内用线程池并发，受 `taskExecutor` 容量限制；跨实例水平扩展不在本次范围
- 容器级脚本沙箱（Podman/Docker）不在本次范围，轻量隔离只防误用不防恶意
- 模型中心 `api_key` 明文存储问题不在本次范围
