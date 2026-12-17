# Design

## Context

动机参见 `proposal.md` - Why。本节只列影响方案选择的现状与约束。

**代码现状（已确认）**
- `WorkflowEngine.run()` 是一个 `while` 循环，`currentId` 每次只推进到一条出边目标（`server/src/main/java/com/aip/platform/workflow/engine/WorkflowEngine.java:159`）；
  条件节点靠 `nextNodeId`/`nextHandle` 两个单值字段传递走向，天然不支持并行
- `WorkflowContext.variables` 是扁平 `LinkedHashMap`，节点输出同时以 `outputVar` 和 `nodeId` 为 key 写入两份；`resolve()` 先按完整 key 查再按 `.` 拆分
- 节点执行器通过 `List<NodeExecutor>` 注入按 `getType()` 注册（`WorkflowEngine.java:60-73`），扩展点清晰，可保留
- `wf_node_run` 每次节点执行一行，`seq_no` 单调递增；`wf_instance` 无版本、无取消字段
- `AgentServiceImpl.callModelWithTools()` 已有工具循环骨架，但解析靠正则匹配 ```tool 代码块（`AgentServiceImpl.java:594-637`）；
  `LlmClient.buildRequestBody()` 不认识 `tools`，`parseResponse()` 只取 `message.content`
- `LlmModel` 有 `supportStream`/`supportJson` 但无 `supportTool`
- `PythonScriptExecutor.execute()` 用 `ProcessBuilder` 直接起子进程，环境变量全量继承（只覆盖 `PYTHONIOENCODING` 等 4 项），超时只 `destroyForcibly()` 杀直接子进程
- 项目无 mapper XML，全部 MyBatis-Plus 注解与 `LambdaQueryWrapper`；有 H2 测试基座（`server/src/test/java/com/aip/platform/jira/` 下 `*H2Base.java`）可复用
- 前端设计器 `web/src/views/workflow/designer/index.vue` 单文件 1034 行，节点配置面板全部内联在 template 里，状态用组件内 `ref`
- 权限：写操作用 `@PreAuthorize("@permissionChecker.has('xxx')")`，超管恒放行；菜单按钮 ID 段：工作流 3000-3013、智能体 4000-4005、技能 6000+、知识库 7000+
- 数据库：MySQL 5.7+ / MariaDB 10.6+，不使用 MySQL 8 专有语法；SQL 脚本要求幂等（`CREATE TABLE IF NOT EXISTS`）

**约束**
- 已有画布 JSON 必须在新引擎下行为不变（用户已发布的工作流不能因升级而改变执行结果）
- ```tool 代码块协议必须保留（用户选择"function calling + 提示词兜底"）
- 不引入容器运行时依赖（用户选择"轻量隔离"，且本机运行时是 Podman，不能假设生产环境有）
- 后端 Java 17+（Spring Boot 3.2.5），可用 `java.net.http`、`ProcessHandle`、虚拟线程不可用（非 Boot 3.3+）

## Goals / Non-Goals

**Goals:**
- 新引擎对旧画布零改动兼容，旧流程执行结果可逐字节对比
- 工具调用在"模型支持/不支持 function calling"两种情况下对外行为一致
- 发布快照使线上运行与草稿编辑彻底解耦
- 沙箱在默认配置下阻止"误用"（读到密钥、连出网、fork 炸弹），配置项可按环境放宽
- 设计器重写后每种节点的配置面板独立成文件，新增节点类型不需要改动画布与面板框架

**Non-Goals:**
- 不做跨实例的水平扩展（并行分支只在单 JVM 内并发）
- 不做容器级隔离，不防蓄意恶意代码
- 不实现定时触发（`SCHEDULE` 触发类型保留字段但不实现调度器）
- 不实现多租户（部门隔离沿用现有 `dept_id` + 数据权限）
- 不改 `llm_model.api_key` 明文存储
- 设计器不做协同编辑

## Decisions

### D1. 引擎：调度器 + 就绪队列，而非递归遍历

**选择**：把 `run()` 重写为"就绪节点调度器"：维护入度表与就绪队列，每次从队列取出全部就绪节点并行提交到 `taskExecutor`，
节点完成后更新后继入度，入度为 0 的后继进入队列，直到队列为空。

**理由**：
- 旧引擎的 `currentId` 单指针是并行的根本障碍；调度器模型下并行分支自然出现（多条出边 → 多个入度为 0 的后继），汇合也自然出现（多入边 → 入度减到 0 才执行）
- 保留 `NodeExecutor` 接口与注册方式，8 个旧执行器只需改"读变量/写输出"的方式
- 不需要递归，循环体通过"子调度器"实现（见 D2），避免栈溢出

**备选**：
- *保留 while 循环 + 在循环内做并行*：条件节点的单值 `nextNodeId` 语义与并行冲突，改动面不比重写小
- *引入现成 DAG 库*：项目刻意不依赖重量级框架，且需要自定义循环/人工介入语义，现成库反而绕

**兼容旧画布**：旧条件节点的出边带 `sourceHandle=branch_N`，执行器仍通过 `context.setNextNodeId(target)` 指定唯一后继；调度器看到 `nextNodeId` 非空时，只把该后继的入度置 0，**其它后继标为 SKIPPED**（不入队，也不阻塞汇合——汇合计算时 SKIPPED 前驱视为已完成）。

### D2. 循环 = 子图 + 子调度器，循环体不画在主图上

**选择**：循环节点的 `data.body` 是一个独立的 `{nodes, edges}` 子图（与主图同 schema），有自己的 `start`/`end`。
执行时为每次迭代创建一个子 `WorkflowContext`（继承父变量快照 + 注入 `item/index/iteration`），用同一个调度器类跑子图；
`while` 模式每轮结束后求值 `breakCondition`，`forEach` 模式按 `concurrency` 用信号量控制并发迭代，输出按输入顺序聚合为数组。

**理由**：
- 主图保持平面，调度器不需要理解"循环体边界"这种特殊拓扑
- 子图可复用全部节点类型（包括嵌套循环，通过递归子调度器，设最大嵌套深度 3）
- 变量作用域天然隔离：子上下文只读继承父变量，迭代内写入不泄漏到父级（除非通过循环节点的 `output`）

**备选**：在主图上用"循环开始/循环结束"两个节点标记区间（Coze 早期做法）——需要调度器识别区间、处理跨区间连线、区间内汇合等大量边界，前端渲染也复杂。

### D3. 变量系统：双层解析，`nodeId.output.*` 为一等公民

**选择**：`WorkflowContext` 内部把每个节点的输出存为 `Map<nodeId, Object>`（`nodeOutputs`），`outputVar` 作为别名表 `Map<alias, nodeId>`。
`resolve(expr)` 顺序：
1. 若 `expr` 以 `sys.` / `conv.` / `item` / `index` / `iteration` 开头 → 系统变量/循环变量/会话变量
2. 按 `.` 拆分，若首段是已执行节点的 `nodeId` 且第二段是 `output` → 走 `nodeOutputs` 取值并继续按路径下钻
3. 完整 `expr` 命中 `variables` 扁平 key → 直接返回（旧写法）
4. 首段命中 `variables` 扁平 key → 下钻（旧写法的 `a.b.c`）
5. 都不命中 → `null`，渲染保留占位符

**理由**：旧执行器通过 `setNodeOutput(node, value)` 同时写两个 key，新实现保持这个写入行为（`nodeOutputs[nodeId]=value` + `variables[outputVar]=value` + `variables[nodeId]=value`），旧画布的 `{{summary}}` 与 `{{code_2}}` 引用全部命中第 3 步，零改动兼容。

**变量树（设计器）**：前端根据画布拓扑 + 每种节点类型的"输出结构描述"（静态推导，如 HTTP 节点输出 `{status, headers, body}`、LLM 节点输出 `string | object`）生成树；运行时真实结构来自 `wf_node_run.output_data`，试运行后可刷新为真实结构。

### D4. 发布快照：独立版本表，运行时读快照不读主表

**选择**：新增 `wf_definition_version`（`version_id, def_id, version, graph_json, input_schema, skill_ids_json, change_log, publish_by, publish_time`）
与 `agent_definition_version`（`agent_id, version, config_json` 整体存 JSON）。`wf_definition` 新增 `published_version` 指向当前线上版本。
运行入口统一走 `SnapshotResolver.resolveWorkflow(defId)` → 返回快照对象；只有设计器"试运行"传 `draft=true` 时才读主表。

**理由**：智能体配置字段多且会继续增长，整体 JSON 比 20 列宽表灵活；工作流画布本来就是 JSON 文本。
基线迁移用一条 `INSERT ... SELECT ... WHERE published=1 AND NOT EXISTS(version)` 完成，幂等。

**备选**：在 `wf_definition` 内加 `published_graph_json` 列——只能保留一个版本，无法做历史与回滚。

### D5. Function calling：`LlmClient` 新增 tools 重载，能力探测由模型标记驱动

**选择**：
- `LlmModel` 新增 `support_tool`（0/1），前端模型编辑页加开关；`LlmClient.buildRequestBody()` 接受可选 `tools`（OpenAI 格式 `[{type:"function", function:{name, description, parameters}}]`）
- `parseResponse()` 识别 `message.tool_calls`，`LlmResponse` 新增 `toolCalls` 字段（`[{id, name, argsJson}]`）与 `finishReason`
- 回灌用 `role=tool` 消息（`tool_call_id` + `content`）；对降级模型仍用 `role=user` 文本回灌（现有做法）
- 新增 `ToolCallStrategy` 接口，两个实现：`NativeToolCallStrategy`（`support_tool=1`）与 `PromptToolCallStrategy`（降级），由 `AgentRuntime` 按模型标记选择；两者的输入输出统一为 `List<ToolCall>` / `List<ToolResult>`

**理由**：不自动探测（先发 tools 看是否 400）是因为部分网关对不认识的字段直接 500，探测会产生额外失败日志；显式标记更可控，且模型编辑页已有 `supportStream`/`supportJson` 两个同类开关，交互一致。

**流式 + 工具**：`stream()` 走 `tools` 时，`delta.tool_calls` 需要按 `index` 累积 `function.arguments` 片段；实现一个 `ToolCallAccumulator`，流结束后若有 tool_calls 则不输出文本而是返回完整 `LlmResponse`。Agent 循环里"工具调用阶段"用非流式调用（需要完整 JSON 才能执行），只有"最终答案阶段"用流式——与现有 `hasCallableScripts()` 分支的思路一致，但改为每轮判断。

### D6. Agent 循环：独立 `AgentRuntime`，`AgentServiceImpl` 瘦身

**选择**：新建 `agent/runtime/` 包：
- `AgentRuntime.run(AgentSnapshot, ConversationState, String userMessage, AgentEventListener)` — 核心循环，不依赖 Spring 事务
- `ToolRegistry.resolveForAgent(snapshot)` → 把 `tools_json` 的 `[{type, refId}]` 解析为可执行 `ToolHandle` 列表（含 JSON Schema）
- `AgentEventListener` 回调 `onToolStart/onToolEnd/onTextDelta/onError`，同步与流式接口各自实现监听器
- `chat` 与 `workflow` 模式分别由 `ChatModeRunner` 与 `WorkflowModeRunner` 实现，共享会话/消息持久化

**理由**：`AgentServiceImpl` 已 905 行，对话逻辑与 CRUD 混在一起；抽出 runtime 后可对循环做单元测试（mock `LlmClient`），且工作流模式能复用引擎。

**工作流模式的人工介入**：引擎在 `question` 节点把实例置为 `WAITING` 并写入 `wf_question`，`WorkflowModeRunner` 把问题作为助手消息返回；下一条用户消息到来时若存在未回复的 `wf_question`，先回复它并恢复实例，而不是启动新运行。

### D7. 工具注册中心：统一 `ToolHandle`，四种 provider

**选择**：`tool_definition` 表 + `ToolProvider` 接口（`BuiltinToolProvider` / `WorkflowToolProvider` / `SkillScriptToolProvider` / `HttpPluginToolProvider`）。
`ToolHandle` = `(name, description, jsonSchema, execute(argsJson) -> resultJson)`。
- `WORKFLOW` 类型：注册时从目标工作流 `input_schema` 生成 Schema；执行时调 `WorkflowEngine.run(snapshot, params, TRIGGER_AGENT)`
- `SKILL_SCRIPT` 类型：`paramDesc` 是 JSON 样例，用样例推导 Schema（类型从样例值推断，全部设为可选并在 description 里说明）；执行走 `SkillScriptService.run()`
- `CUSTOM_HTTP` 类型：`config_json` 存 `{method, url, headers, auth, params:[{name,in,required,type}], extractPath}`；OpenAPI 导入用 `swagger-parser`（`io.swagger.parser.v3:swagger-parser-v3`，已支持 3.x JSON/YAML）

**名称清洗**：function calling 要求 `^[a-zA-Z0-9_-]{1,64}$`，`ToolHandle.name` 统一做 `[^a-zA-Z0-9_-] → _` 替换并截断到 64，内部用 `originalRef` 映射回来源。

**备选**：不建独立表，把工具直接放 `agent_definition.tools_json`——无法复用、无法统一治理，且工作流作为工具需要跨对象引用。

### D8. 开放 API：独立鉴权过滤器，密钥存哈希

**选择**：`ApiAuthFilter`（`OncePerRequestFilter`，`Order` 在 JWT 过滤器之前）只拦截 `/api/open/**`：解析 `Bearer pat_xxx`，SHA-256 后查 `api_key` 表（`key_hash` 有索引），校验状态、有效期、目标对象匹配、限流（Redis 不可用，用 Caffeine? 项目无此依赖 → 用 `ConcurrentHashMap<keyId, TokenBucket>` 内存桶，单实例够用）。
通过后把 `ApiKeyPrincipal` 放入 `SecurityContext`，`userId` 取密钥的 `create_by`，下游复用现有 service。

**理由**：开放接口不能走 JWT（外部系统没有登录态），也不应复用用户 token；独立过滤器让 `SecurityConfig` 只需 `permitAll` 一个前缀。

**备选**：JWT 里塞 API key claim——外部系统拿不到 JWT，不成立。

### D9. 沙箱：分层防御，默认收紧

**选择**（全部在 `PythonScriptExecutor` 内实现，配置前缀 `platform.skill.python.sandbox.*`）：

| 层 | 措施 | 实现 |
|---|---|---|
| 启动 | `-I` 隔离模式 | `argv` 加 `-I`，`-E -s` 隐含 |
| 环境 | 环境变量白名单 | `pb.environment().clear()` 后只放 `PATH/SystemRoot/WINDIR/TEMP/TMP/HOME/LANG/LOCODE` + `SKILL_*` |
| 代码 | `bootstrap.py` 审计钩子 | `-I` 模式会忽略 `PYTHONPATH`，因此不能靠注入 `sitecustomize.py`。启动命令改为 `python -I <sandbox>/bootstrap.py <script> [args]`：`bootstrap.py` 先 `sys.addaudithook` 再 `runpy.run_path(script, run_name="__main__")`，对脚本透明 |
| 网络 | 审计事件 `socket.connect` 读目标 host 比对白名单 | 白名单通过 `SKILL_NET_ALLOWLIST` 环境变量传入（逗号分隔，支持 `*.example.com`） |
| 进程 | 审计事件 `subprocess.Popen` / `os.system` / `os.fork` / `os.exec` / `os.spawn` 一律拦截 | 无白名单 |
| 资源 | POSIX：`bootstrap.py` 里 `resource.setrlimit(RLIMIT_AS, RLIMIT_CPU)`；Windows：Job Object | Windows 通过 `jna`（`net.java.dev.jna:jna-platform`）调 `CreateJobObjectW` + `JOB_OBJECT_LIMIT_PROCESS_MEMORY` + `JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE`，同时解决进程树终止 |
| 并发 | 全局 `Semaphore` + 每用户 `Semaphore`（`ConcurrentHashMap<userId, Semaphore>`） | 等待超时 `acquire(timeout)` |
| 终止 | POSIX：`setsid` 启动 + `kill -9 -pgid`；Windows：Job Object `TerminateJobObject` | 替代现在只杀直接子进程的 `destroyForcibly()` |

**依赖新增**：`net.java.dev.jna:jna-platform:5.14.0`（Windows 才加载，POSIX 不触发）。这是本次唯一的原生依赖；备选是只靠 `-I` + 审计钩子放弃资源限额，但 Windows 下无 Job Object 则无法可靠杀进程树，权衡后引入。

**审计钩子的局限**：`sys.addaudithook` 可以被脚本 `ctypes` 直接调 syscall 绕过——这是"轻量隔离"的既定边界（防误用不防恶意），在 `Risks` 中记录。

### D10. 设计器：Pinia + 命令栈 + 组件按节点类型拆分

**选择**：
- 目录结构 `web/src/views/workflow/designer/`：
  - `index.vue`（布局壳，<100 行）
  - `components/NodePanel.vue`、`Canvas.vue`、`PropertyPanel.vue`、`VariablePicker.vue`、`Minimap.vue`、`RunPanel.vue`、`ConditionEditor.vue`
  - `nodes/<type>/Node.vue` + `nodes/<type>/Panel.vue`（每种节点两个文件，通过 `nodes/index.js` 注册表动态加载）
  - `store/designer.js`（Pinia：nodes/edges/selection/clipboard/history）
  - `composables/useHistory.js`（命令栈：`addNode/removeNode/updateNodeData/connect/disconnect/move/paste`，上限 100 步）
- 画布用 Vue Flow 的 `nodeTypes` 注册自定义节点组件；循环体用 Vue Flow 的 `parent`/`extent` 子节点渲染为可折叠容器，**双击进入子图编辑**（切换到子图画布，面包屑导航返回）
- 变量选择器：`VariablePicker.vue` 弹出树，选中后向当前输入框光标处插入 `{{nodeId.output.path}}`

**备选**：引入 LogicFlow/X6 重写——迁移成本高且团队已熟悉 Vue Flow；用户要求"整体重写设计器"，重写的是组件结构与状态管理，不是换画布库。

**兼容旧路由**：`/workflow/designer/:defId?` 不变。

### D11. 数据模型变更清单

```sql
-- 新增表
wf_definition_version(version_id PK, def_id, version, graph_json MEDIUMTEXT, input_schema TEXT,
  skill_ids_json VARCHAR(512), change_log VARCHAR(500), publish_by, publish_time, UNIQUE(def_id, version))
agent_definition_version(version_id PK, agent_id, version, config_json MEDIUMTEXT,
  change_log, publish_by, publish_time, UNIQUE(agent_id, version))
tool_definition(tool_id PK, tool_code UNIQUE, tool_name, tool_type, description, icon,
  input_schema TEXT, output_desc TEXT, ref_type, ref_id, config_json MEDIUMTEXT,
  dept_id, status TINYINT, create_by, create_time, update_by, update_time)
api_key(key_id PK, key_hash VARCHAR(64) UNIQUE, key_prefix VARCHAR(12), biz_type, biz_id,
  name, expire_time, rate_limit_pm INT, status TINYINT, last_used_time, create_by, create_time)
api_call_log(log_id PK, key_id, biz_type, biz_id, request_summary TEXT, status_code, cost_ms,
  error_msg, create_time)
app_favorite(fav_id PK, biz_type, biz_id, user_id, create_time, UNIQUE(biz_type, biz_id, user_id))
wf_question(question_id PK, instance_id, node_id, question TEXT, answer TEXT, status, create_time, answer_time, answer_by)

-- 修改表（ALTER，幂等：先查 information_schema）
wf_definition      + published_version INT NULL, + store_listed TINYINT DEFAULT 1, + audit_status VARCHAR(16) NULL
wf_instance        + def_version INT NULL, + cancel_flag TINYINT DEFAULT 0, + parent_run_id BIGINT NULL
wf_node_run        + iteration INT NULL, + retry_count INT DEFAULT 0, + error_policy VARCHAR(16) NULL
agent_definition   + mode VARCHAR(16) DEFAULT 'chat', + workflow_id BIGINT NULL, + published_version INT NULL,
                   + store_listed TINYINT DEFAULT 1, + audit_status VARCHAR(16) NULL, + use_count INT DEFAULT 0, + last_used_time
agent_conversation  + variables_json TEXT, + mode VARCHAR(16)
agent_message      + tool_calls_json MEDIUMTEXT, + tool_results_json MEDIUMTEXT
llm_model          + support_tool TINYINT DEFAULT 0, + support_vision TINYINT DEFAULT 0
```

SQL 文件：`sql/lowcode-upgrade.sql`，用 `CREATE TABLE IF NOT EXISTS` + 存储过程包裹 `ALTER`（项目 `fix-*.sql` 已有此模式），末尾执行基线快照迁移。

### D12. 菜单与权限

| 菜单 ID | 名称 | 路径 | 权限前缀 |
|---|---|---|---|
| 800 | 工具/插件 | `/tools` | `tools:def:*`（8010-8013） |
| 810 | API 密钥 | `/publish/apikey` | `publish:apikey:*`（8110-8112） |
| 820 | 应用广场 | `/store` | 登录即可（无按钮权限） |
| 830 | 发布审核 | `/publish/audit` | `publish:audit:review`（8310） |

工作流 300x、智能体 400x 段新增：`workflow:def:version`（3006 版本历史/回滚）、`agent:def:version`（4006）、
`workflow:question:answer`（3014 人工介入回复）。默认授权给管理员与部门主管角色（与现有脚本权限一致）。

## Risks / Trade-offs

- [旧画布在新引擎下行为漂移] → 为 `schema.sql` 里的示例工作流 + 人工构造的 5 类旧画布（单链、条件、默认分支、无 target 分支、agent 节点）写"金标准"对比测试：升级前录制 `wf_node_run` 序列，升级后断言一致
- [`-I` 模式破坏依赖用户 site-packages 的现有脚本] → 提供 `platform.skill.python.sandbox.isolated=false` 回退开关（默认 true），并在 CHANGELOG 中说明；`SkillDirInitializer` 扫描时对 `import` 做静态检查给出提示
- [审计钩子被 `ctypes`/C 扩展绕过] → 明确为 Non-Goal，文档说明"防误用不防恶意"；需要强隔离时后续接容器
- [JNA 在 Windows 的兼容性] → 只在 `os.name=windows` 时加载 Job Object 实现，加载失败降级为 `destroyForcibly` 并打 WARN，不阻断脚本执行
- [并行分支消耗 `taskExecutor` 线程导致 HTTP 请求线程饥饿] → 为引擎单独配置 `workflowExecutor`（核心 8、最大 32、队列 200），与 `taskExecutor` 隔离；并行度超过 8 时排队
- [Agent 循环放大 token 消耗] → 每轮把工具结果截断到 8000 字符；`max_tool_rounds` 默认 5（现有 3 偏小）；在 `llm_call_log` 里累计整轮 token 便于审计
- [内存限流器在多实例下不准] → Non-Goal；预留 `platform.ratelimit.store=memory|db` 配置位
- [设计器重写周期长，期间旧设计器仍需可用] → 新设计器放 `designer-v2/` 路由并行开发，完成切换路由后删除旧目录；旧画布 JSON 不需要迁移
- [`wf_node_run` 单表膨胀] → 循环迭代每次写一行，`iteration` 列区分；按 `instance_id` 索引已够用，实例删除级联清理已有

## Migration Plan

1. **执行 `sql/lowcode-upgrade.sql`**（幂等，含基线快照迁移：`published=1` 的工作流与 `status=1` 的智能体各生成 v1）
2. **部署后端**：新引擎上线即接管所有运行；旧 `graph_json` 原样可读
3. **配置 `application.yml`**：
   - 新增 `platform.workflow.executor.*`（线程池）
   - 新增 `platform.skill.python.sandbox.*`（默认收紧）；如现有脚本需联网，加 `net-allowlist`
   - `platform.publish.audit-enabled: false`
4. **部署前端**：切换 `/workflow/designer` 到新设计器
5. **回滚**：还原后端 jar 即可——新表不影响旧代码（旧代码不读 `published_version`），`ALTER` 新增列全部带默认值或可空；`support_tool` 列旧代码忽略
6. **模型中心**：上线后手动为支持 function calling 的模型勾选"支持工具调用"，未勾选的模型自动走提示词兜底，不影响可用性

## Open Questions

- 应用广场是否需要"模板"概念（从广场复制一个应用到自己的工作区再编辑）？不影响本次 spec，可在后续变更中加入
- 工作流是否需要"导入/导出 JSON"能力？设计器重写后容易加，但不属于本次范围
- 发布审核是否需要多级审核？本次只做单级
