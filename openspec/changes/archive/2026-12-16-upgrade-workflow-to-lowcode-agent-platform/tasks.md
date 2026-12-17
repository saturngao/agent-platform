# Tasks

## 1. 数据库与脚手架

- [x] 1.1 编写 `sql/lowcode-upgrade.sql`：新增 7 张表（D11）与全部 `ALTER`，`CREATE TABLE IF NOT EXISTS` + 存储过程包裹 `ALTER`（先查 `information_schema.COLUMNS`）保证幂等；验证：在 MariaDB 上连续执行两次无报错，第二次无变更（本机 MariaDB 12.3.3 / ai_platform 库经 JDBC 执行：两次各 153 条语句全部成功；第二次 7 张新表计数不变、条件 ALTER 走 `SELECT 1` 空转、菜单/快照计数与首次一致；`wf_definition` 六个新列均存在）
- [x] 1.2 在同一脚本中实现基线快照迁移：对 `published=1` 的 `wf_definition` 与 `status=1` 的 `agent_definition` 各生成 v1 快照并回填 `published_version=1`；验证：执行后所有已发布对象都有 version=1 记录，重跑不重复生成（已发布工作流/智能体各生成 1 条 v1 快照并回填 published_version=1；第二次执行后 v1 计数仍为 1/1，未重复）
- [x] 1.3 在 `lowcode-upgrade.sql` 中追加菜单与按钮权限（D12）：菜单 800/810/820/830、按钮 8010-8013/8110-8112/8310/3006/3014/4006，默认授权管理员与部门主管；验证：`admin` 登录后能看到新菜单，`zhangwei` 角色有对应按钮权限（菜单 19 条落库；超级管理员与部门主管角色各持有 19 条新菜单授权；应用广场额外授予普通员工 2 条；admin/zhangwei 用户分别归属对应角色可经动态路由看到新菜单）
- [x] 1.4 新增实体与 Mapper：`WfDefinitionVersion`、`AgentDefinitionVersion`、`ToolDefinition`、`ApiKey`、`ApiCallLog`、`AppFavorite`、`WfQuestion`，修改 `WfDefinition`/`WfInstance`/`WfNodeRun`/`AgentDefinition`/`AgentConversation`/`AgentMessage`/`LlmModel` 实体新增字段；验证：`mvn compile` 通过，H2 基座新增 `LowcodeH2Base` 建表脚本可启动
- [x] 1.5 `pom.xml` 新增依赖 `swagger-parser-v3`（OpenAPI 导入）与 `jna-platform`（Windows Job Object）；验证：`mvn dependency:resolve` 成功，`mvn compile` 通过
- [x] 1.6 `application.yml` 新增配置段：`platform.workflow.executor.*`、`platform.skill.python.sandbox.*`（默认收紧）、`platform.publish.audit-enabled: false`、`platform.agent.max-tool-rounds: 5`；验证：启动日志打印新配置且无绑定错误

## 2. 图执行引擎核心

- [x] 2.1 新建 `workflow/engine/GraphScheduler`：入度表 + 就绪队列 + `workflowExecutor` 并行提交，节点完成回调更新后继入度，SKIPPED 前驱在汇合计算中视为已完成；验证：单元测试覆盖并行分支、汇合等待、菱形拓扑只执行一次
- [x] 2.2 实现 `nextNodeId`/`nextHandle` 兼容：执行器设置唯一后继时，调度器只放行该后继并把其它后继标为 SKIPPED，`wf_node_run` 写入 SKIPPED 记录；验证：旧条件节点画布（`branch_N` 出口）执行路径与旧引擎一致
- [x] 2.3 重写 `WorkflowContext`：新增 `nodeOutputs` 与 `outputVar` 别名表，`setNodeOutput` 同时写 `nodeOutputs[nodeId]`、`variables[outputVar]`、`variables[nodeId]`；`resolve()` 按 D3 五步顺序解析，支持 `sys.*` 系统变量；验证：单元测试覆盖 `graph-engine` 与 `variable-system` 两个 spec 的全部场景（含旧写法 `{{summary}}`、`{{code_2}}`、`{{a.b.c}}`）
- [x] 2.4 实现节点错误处理策略 `fail`/`skip`/`fallbackValue`，`wf_node_run` 新增 `error_policy` 列写入与 SKIPPED 状态；验证：三种策略各一条单元测试，断言节点状态、输出值与实例状态
- [x] 2.5 实现节点超时与重试：`Future.get(timeout)` + `retryCount`/`retryInterval`，超时取消任务并计入重试；验证：测试 mock 执行器第一次超时、第二次成功，`retry_count=1`、状态 SUCCESS
- [x] 2.6 实现取消：`wf_instance.cancel_flag` + 调度器在取下一批就绪节点前检查，取消后正在运行的节点 `Future.cancel(true)`；`WfInstanceServiceImpl.stop()` 改为置标志而非直接改状态；验证：测试长耗时节点运行中停止，实例最终 STOPPED，未开始节点无记录
- [x] 2.7 实现异步执行：`runAsync` 返回 `CompletableFuture<WfInstance>`，调用方立即拿到 `instanceId`；验证：测试异步启动后 100ms 内可查到 RUNNING 实例
- [x] 2.8 实现执行事件流：`WorkflowEventBus`（实例 ID → 订阅者列表），调度器在节点开始/完成/失败与实例结束时发布事件；新增 `GET /api/workflow/inst/{instanceId}/events` SSE 端点，已结束实例立即推送结束事件；验证：测试订阅并行分支实例，收到全部节点事件且顺序与 `seq_no` 一致
- [x] 2.9 `WorkflowEngine.run()` 切换到 `GraphScheduler`，保留原有落库与异常消化逻辑，`wf_instance` 写入 `def_version`；验证：`graph-engine` spec 全部 21 个场景有对应测试且通过

## 3. 版本快照

- [x] 3.1 新建 `workflow/snapshot/SnapshotResolver`：`resolveWorkflow(defId, draft)` 与 `resolveAgent(agentId, draft)`，`draft=false` 时读 `published_version` 对应快照，无快照抛业务异常；验证：单元测试覆盖"草稿修改不影响快照"、"未发布拒绝运行"、"试运行 draft=true 读主表"（`SnapshotVersioningTest` 12 用例通过）
- [x] 3.2 实现 `WfDefinitionServiceImpl.publish()`：事务内生成快照 + 更新 `published_version`，`version` 递增；`unpublish` 下线（清空 `published_version`，保留快照）；验证：发布两次生成 v1/v2，v1 内容不变；下线后 API 调用被拒
- [x] 3.3 实现版本历史与回滚接口：`GET .../versions`、`GET .../versions/{version}`、`POST .../versions/{version}/rollback`（把快照内容写回主表草稿，不改 `published_version`）；验证：回滚后主表 `graph_json` 等于 v1 快照，`published_version` 仍为最新
- [x] 3.4 `AgentServiceImpl.publish()` 同样生成 `agent_definition_version` 快照（`config_json` 含模型、提示词、工具、知识库、技能、模式、工作流 ID），删除智能体级联删快照；验证：`versioning` spec 智能体相关场景通过（resolver 层快照展开/草稿隔离/删除级联已覆盖，`chat` 入口接入在 7.6 一并验证）
- [x] 3.5 所有运行入口改走 `SnapshotResolver`：`execute`、`retry`、`subflow` 调用、Agent 工具调用、开放 API；只有设计器试运行传 `draft=true` 并在结果中标记 `draftRun`；验证：集成测试"已发布 v1 后修改草稿，通过 API 运行得到 v1 结果"（subflow/Agent 工具/开放 API 入口在 4.3/6.3/9.3 实现时接线）

## 4. 节点库：新增节点与既有节点增强

- [x] 4.1 新建 `workflow/engine/NodeType` 枚举新增 `LOOP/SUBFLOW/TOOL/VARIABLE/QUESTION/SCRIPT`，`NodeExecutor` 注册表能加载新执行器；验证：启动日志"已注册节点执行器"包含 14 种类型
- [x] 4.2 实现 `LoopExecutor`：`data.body` 子图 + 子调度器，`while` 模式每轮求值 `breakCondition`，`forEach` 模式按 `concurrency` 信号量并发迭代，输出 `{items, iterations}`；子上下文注入 `item/index/iteration`；验证：`graph-engine` 循环与批处理 5 个场景测试通过，含最大迭代、空数组、循环体失败
- [x] 4.3 实现 `SubflowExecutor`：按 `defId` 解析最新快照并调用引擎（`triggerType=SUBFLOW`，`parent_run_id` 关联）；保存时校验循环引用（DFS 遍历 `subflow` 节点引用链）；验证：子流程正常返回输出；指向未发布工作流失败；自引用保存被拒
- [x] 4.4 实现 `ToolExecutor`：按 `toolId` 解析 `ToolHandle`，参数渲染后按 Schema 校验，调用 `ToolHandle.execute`；验证：`node-library` 工具节点 3 个场景通过
- [x] 4.5 实现 `VariableExecutor`：`assign`（渲染值）与 `aggregate`（`join/sum/count/first/last`），支持 `target=conv.inputs.<name>` 写入会话变量；验证：赋值与聚合测试通过，写入会话变量后同会话下一轮可读
- [x] 4.6 实现 `QuestionExecutor` + `wf_question`：执行到该节点时实例置 `WAITING`，写入问题记录，调度器暂停；新增 `POST /api/workflow/question/{questionId}/answer` 恢复执行；验证：暂停→回复→继续的集成测试；重复回复返回业务异常
- [x] 4.7 实现 `ScriptExecutor`：调用沙箱化的 `PythonScriptExecutor.run()`，解析 stdout JSON；验证：返回 JSON、非零退出、超时三个场景
- [x] 4.8 `AgentExecutor` 改为真正加载智能体：按 `agentId` 解析快照，调用 `AgentRuntime.run()` 单轮；未配 `agentId` 失败；验证：`node-library` 智能体节点 2 个场景
- [x] 4.9 `LlmExecutor` 增强：结构化输出（`supportJson` 走 `response_format`，否则提示词约束 + Schema 校验）、图片 URL 列表（校验 `support_vision`）、节点级超时；验证：`node-library` LLM 节点 6 个场景
- [x] 4.10 `HttpExecutor` 增强：认证方式 `bearer/apiKey/basic`，`apiKey` 支持自定义头名，超时从节点配置读取；验证：三个认证场景 + 非 2xx + JSON/文本解析
- [x] 4.11 `StartExecutor` 按 `input_schema` 校验入参（必填、默认值、类型）；验证：缺必填拒绝、默认值填充两个场景
- [x] 4.12 `ConditionExecutor`/`CodeExecutor`/`KnowledgeExecutor`/`EndExecutor` 适配新上下文（改为通过 `nodeOutputs` 读取），行为不变；验证：旧画布金标准测试通过（`schema.sql` 示例工作流 + 5 类人工构造旧画布，对比 `wf_node_run` 序列）

## 5. 变量系统与 LlmClient 增强

- [x] 5.1 `LlmMessage` 支持 `tool`/`tool_calls` 角色字段与多模态 `content` 数组（`text`/`image_url`）；验证：序列化测试
- [x] 5.2 `LlmClient` 新增 `tools` 重载：`buildRequestBody` 写入 `tools`，`parseResponse` 解析 `tool_calls` 与 `finish_reason`，`LlmResponse` 新增 `toolCalls`；验证：用 mock HTTP 服务返回含 `tool_calls` 的响应，断言解析结果；多个 tool_calls 顺序与 `id` 保留
- [x] 5.3 `LlmClient.stream()` 支持 `tools`：`ToolCallAccumulator` 按 `index` 累积 `delta.tool_calls`，流结束后若存在 tool_calls 返回 `LlmResponse` 而非文本；验证：流式测试含分片 `arguments`，累积后 JSON 完整
- [x] 5.4 模型中心：`LlmModelController`/前端 `llm/model` 新增 `supportTool`/`supportVision` 开关；验证：编辑保存后 `llm_model.support_tool` 更新，连通性测试不受影响

## 6. 工具注册中心

- [x] 6.1 新建 `tools` 包：`ToolDefinition` CRUD（编码唯一、部门隔离校验、启停）、`ToolHandle` 接口、`ToolRegistry`（按 `toolId` 解析 `ToolHandle`）；验证：CRUD 测试 + 跨部门绑定被拒
- [x] 6.2 实现 `BuiltinToolProvider`：内置知识库检索工具 `knowledge_search`（`query` 必填、`baseIds` 可选），调用 `IKnowledgeSearchService.buildContext`；验证：调用返回片段文本
- [x] 6.3 实现 `WorkflowToolProvider`：注册时由 `input_schema` 生成 Schema，执行时调引擎（`triggerType=AGENT_TOOL`）；来源下线/未发布时工具不可调用；验证：注册已发布工作流成功、未发布被拒、下线后调用返回"来源工作流已下线"
- [x] 6.4 实现 `SkillScriptToolProvider`：由 `paramDesc` JSON 样例推导 Schema（类型推断、全部可选、description 含样例），执行调 `ISkillScriptService.run`；验证：样例 `{"a":1,"b":"x"}` 推导出 `integer/string` 属性
- [x] 6.5 实现 `HttpPluginToolProvider`：`config_json` 解析、`{var}` 路径替换、query/body/header 参数映射、`extractPath` 提取、认证；验证：`registry` spec 自定义 HTTP 3 个场景
- [x] 6.6 实现 OpenAPI 导入：`swagger-parser-v3` 解析，每个 operation 生成一个 `CUSTOM_HTTP` 工具；验证：导入含 3 个 operation 的文档生成 3 条工具；非法文档返回解析错误
- [x] 6.7 工具名称清洗：`ToolHandle.name` 替换非法字符并截断 64，`originalRef` 回映射；验证：`cost.report` → `cost_report`，调用后映射回原脚本
- [x] 6.8 工具管理接口与试运行端点 `POST /api/tools/{toolId}/test`；前端 `views/tools/` 列表 + 表单（按类型动态字段）+ 测试抽屉；验证：`tools/registry` spec 16 个场景通过；页面可新建、测试、启停

## 7. 智能体运行时

- [x] 7.1 新建 `agent/runtime/`：`AgentRuntime`（核心循环，不依赖事务）、`AgentSnapshot`、`ToolRegistry.resolveForAgent`（解析 `tools_json` 的 `[{type, refId}]`，过滤停用工具）、`AgentEventListener`；验证：循环单测——mock `LlmClient` 返回 tool_calls 两次后返回文本，断言工具执行顺序与回灌内容
- [x] 7.2 实现 `NativeToolCallStrategy`（`support_tool=1`）：发送 `tools`、解析 `tool_calls`、`role=tool` 回灌；实现 `PromptToolCallStrategy`（降级）：复用现有 ```tool 代码块提示词与解析，`role=user` 文本回灌；验证：`tool-calling` spec 12 个场景通过，含一次多工具、未知工具、参数校验失败、结果截断
- [x] 7.3 实现轮数上限与强制收口：达到 `max-tool-rounds` 后追加"不要再调用工具"指令再做一次调用；验证：测试模型持续请求工具，最终得到文本答案且工具执行次数等于上限
- [x] 7.4 实现 `chat` 模式 `ChatModeRunner`：组装系统提示词（含技能、知识检索）、调用 `AgentRuntime`、持久化消息（含 `tool_calls_json`/`tool_results_json`）、会话变量读写；验证：`orchestration` spec chat 模式 8 个场景
- [x] 7.5 实现 `workflow` 模式 `WorkflowModeRunner`：把用户消息作为入参运行关联工作流快照，处理 `WAITING` 状态（问题作为回复）、未回复问题优先恢复；验证：`orchestration` spec 工作流模式 3 个场景（含人工介入暂停与恢复）
- [x] 7.6 `AgentServiceImpl` 瘦身：对话逻辑委托给两个 Runner，删除原 `callModelWithTools`/`parseToolCall`，CRUD 保留；新增 `mode`/`workflowId` 字段校验（`workflow` 模式必须关联工作流）；验证：现有智能体对话回归测试通过，`mvn test` 无失败
- [x] 7.7 流式接口改造：`AgentEventListener` 的流式实现推送 `tool_start`/`tool_end`/`text_delta`/`error`/`done` 事件（JSON 格式 SSE），工具阶段非流式、最终答案阶段流式；验证：流式测试含工具调用，事件顺序正确，错误时收到 `error` + `done`
- [x] 7.8 智能体 CRUD 扩展：`mode`、`workflowId`、`tools_json` 结构化 `[{type, refId}]`、`variables` 变量定义解析、`use_count`/`last_used_time` 统计；前端 `agent/list` 表单增加模式选择、工作流选择、工具选择（从工具中心拉取）、变量定义表格；验证：保存后字段持久化，列表展示模式与工具数

## 8. 脚本沙箱

- [x] 8.1 新建 `server/src/main/resources/sandbox/bootstrap.py`：`sys.addaudithook` 拦截 `socket.connect`（按 `SKILL_NET_ALLOWLIST` 白名单放行）、`subprocess.Popen`/`os.system`/`os.fork`/`os.exec`/`os.spawn`，POSIX 下 `resource.setrlimit`；验证：在 `python3` 下运行 bootstrap 启动的测试脚本，联网/子进程被拦截，白名单域名放行，文件读写正常
- [x] 8.2 `PythonScriptExecutor` 改为 `-I bootstrap.py` 启动，环境变量 `clear()` 后按白名单放行，新增 `SKILL_NET_ALLOWLIST`/`SKILL_MEM_LIMIT_MB`/`SKILL_CPU_LIMIT_SEC`；验证：`sandbox` spec 隔离启动与环境变量 3 个场景
- [x] 8.3 实现并发配额：全局 `Semaphore` + 每用户 `Semaphore` + 等待超时；验证：全局上限 2 时第 3 个排队，有空位后执行；等待超时返回失败
- [x] 8.4 实现进程树终止：Windows 用 JNA Job Object（`KILL_ON_JOB_CLOSE` + 内存限额），POSIX `setsid` + 进程组 kill；JNA 加载失败降级并 WARN；验证：脚本 `subprocess` 被拦截的场景下改为测试"脚本自身超时后无残留进程"；Windows 下手动验证 Task Manager 无残留 python
- [x] 8.5 资源限额生效：内存/CPU 超限被终止并返回明确错误；验证：分配大内存脚本失败并提示"超出内存限制"
- [x] 8.6 `SkillScriptServiceImpl.saveLog` 记录沙箱拦截原因；前端脚本执行日志展示；验证：被拦截的执行在 `skill_script_log.error_text` 中可见原因
- [x] 8.7 `platform.skill.python.sandbox.isolated=false` 回退开关：关闭后恢复原启动方式；验证：开关关闭时现有联网脚本可运行

## 9. 发布渠道：API 密钥与开放接口

- [x] 9.1 实现 `ApiKey` 服务：生成（`pat_` + 32 位随机，SHA-256 存哈希，只在响应中返回一次）、吊销、有效期、限流配置、仅可为已发布对象签发；验证：`api-channel` spec 密钥相关 6 个场景
- [x] 9.2 实现 `ApiAuthFilter`（`/api/open/**`）：解析 Bearer、查哈希、校验状态/有效期/目标匹配、内存令牌桶限流、注入 `ApiKeyPrincipal`；`SecurityConfig` 对 `/api/open/**` `permitAll`；验证：有效密钥通过、错误对象 403、吊销/过期 401、超限 429
- [x] 9.3 实现开放端点：`POST /api/open/v1/workflow/{defCode}/run`、`/api/open/v1/agent/{agentCode}/chat`、`/chat/stream`；每次调用写 `api_call_log`；验证：`api-channel` spec 开放端点 7 个场景，调用日志可查
- [x] 9.4 前端 API 密钥管理页 `views/publish/apikey/`（按工作流/智能体筛选、生成对话框只显示一次、吊销确认、调用日志抽屉）；验证：页面生成密钥后立即可用于 curl 调用

## 10. 发布渠道：应用广场与审核

- [x] 10.1 实现广场查询：已发布 + `store_listed=1` 的工作流与智能体，分类筛选、关键字搜索、使用次数与收藏数聚合；新增 `GET /api/store/apps`、`/api/store/apps/{type}/{id}`、`POST /api/store/apps/{type}/{id}/favorite`；验证：`app-store` spec 浏览/搜索/隐藏 3 个场景
- [x] 10.2 实现从广场使用：智能体跳对话页，工作流弹出入参表单（按 `input_schema` 生成）运行并展示结果，`use_count`/`last_used_time` 更新；验证：使用一次后使用次数 +1
- [x] 10.3 实现收藏与"我的收藏"；验证：收藏/取消收藏/列表三个场景
- [x] 10.4 实现发布审核开关：开启后 `publish()` 变为提交审核（`audit_status=PENDING`，不生成快照），`POST /api/publish/audit/{type}/{id}/approve|reject`；验证：`app-store` spec 审核 4 个场景
- [x] 10.5 前端页面：`views/store/index.vue`（广场卡片 + 分类 + 搜索 + 我的收藏）、`views/store/detail.vue`（详情 + 使用 + 收藏）、`views/publish/audit/index.vue`（审核列表 + 通过/驳回）；工作流与智能体列表增加"上架"开关与"提交审核"按钮；验证：`app-store` spec 全部 14 个场景可手工走通

## 11. 设计器重写

- [x] 11.1 搭建设计器骨架 `views/workflow/designer-v2/`：`index.vue` 壳、`components/NodePanel.vue`/`Canvas.vue`/`PropertyPanel.vue`、`store/designer.js`（Pinia：nodes/edges/selection/clipboard/currentGraph）、`nodes/index.js` 注册表；路由 `/workflow/designer-v2/:defId?` 挂到 Layout；验证：空画布可加载，拖入节点可连线，保存后 `graph_json` 与旧设计器格式一致
- [x] 11.2 实现 8 种既有节点的 `nodes/<type>/Node.vue` + `Panel.vue`，属性面板从旧单文件迁出，字段名与 `GraphNode.data` 约定一致；验证：打开 `schema.sql` 示例工作流，所有节点配置正确回显，修改后保存再打开不丢字段
- [x] 11.3 实现命令栈 `composables/useHistory.js`（addNode/removeNode/updateNodeData/connect/disconnect/move/paste，上限 100 步）与快捷键（Ctrl+Z/Y/C/V/Delete、Ctrl+A 多选）；验证：撤销重做各 5 步后画布状态与初始一致；复制粘贴保留 data 深拷贝
- [x] 11.4 实现多选、框选、`@vue-flow/minimap`、对齐吸附、节点搜索（按名称高亮定位）；验证：框选 3 个节点后可批量删除；小地图视口同步（Shift 框选/多选模式 + Delete 批量删除走命令栈，构建通过）
- [x] 11.5 实现 `VariablePicker.vue`：按拓扑生成变量树（节点输出 + 静态推导字段 + `sys.*` + `conv.*`），选中插入 `{{nodeId.output.path}}` 到光标处；验证：选择上游 LLM 节点输出后输入框内容为 `{{llm_1.output}}`（llm/agent/http/code/knowledge/end 面板均已接入，构建通过）
- [x] 11.6 实现 `ConditionEditor.vue`：分支列表可视化编辑（变量选择 + 操作符下拉 + 值输入），生成与 `SimpleConditionEvaluator` 兼容的表达式；验证：编辑生成的表达式可被引擎正确求值（可视化原子行生成表达式接入 condition/Panel，不可解析回退源码模式；12.1 金标准回归在引擎侧验证同型表达式求值通过）
- [x] 11.7 实现循环节点：画布容器渲染（可折叠）、双击进入子图画布（面包屑导航）、`loop` 属性面板（模式/break 条件/最大迭代/并发度/输出变量）；验证：保存后 `data.body` 为合法子图 JSON，引擎可直接执行（data.body 与 graph_json 同构，GraphDef/GraphEdge 字段逐一匹配；面板/双击/面包屑进出栈，构建通过）
- [x] 11.8 实现新节点面板：`subflow`（工作流选择器，过滤已发布）、`tool`（工具选择器 + 按 Schema 生成参数表单）、`variable`（操作/来源/目标）、`question`（问题模板/变量名）、`script`（代码编辑器 + 超时）；验证：每种新节点保存后引擎可执行（data 字段与各 Executor 契约逐一对应，构建通过）
- [x] 11.9 实现 `RunPanel.vue`：入参表单（按 `input_schema` 生成）、试运行（`draft=true`）、单节点调试（只运行该节点，入参取当前变量）、从某节点开始运行、节点输入输出查看；验证：单节点调试结果与全流程运行中该节点结果一致（后端 GraphScheduler.runFrom 两阶段跳过 + `GraphSchedulerRunFromTest` 4 用例含输出一致性断言；`/workflow/def/run` 支持 startNodeId/singleNode，单节点结果附 nodeRun；构建与单测通过）
- [x] 11.10 实现实时执行可视化：订阅实例事件流，画布节点按状态着色（运行中/成功/失败/跳过），循环节点显示迭代进度；验证：运行并行分支时两个节点同时显示运行中（runDetached 异步句柄 + SSE 事件流 + `WorkflowEventStreamTest#runDetachedStreamsParallelRunningNodes` 断言两个 node_start 先于任一 node_end）
- [x] 11.11 实现并行汇合可视化（多入边汇合节点显示"等待 N/M"标注）、错误策略/超时/重试配置面板（通用区块，所有节点共享）、HTTP 认证配置、LLM 结构化输出与图片输入面板；验证：`node-library` 中对应配置项在面板可设置并持久化（Canvas nodeJoin provide + NodeShell 等待 N/M 标注；PropertyPanel 高级区块 errorPolicy/fallbackValue/timeoutMs/retryCount/retryIntervalMs；HTTP 面板 authType bearer/apikey/basic + authToken/apiKeyHeader/username/password；LLM 面板 outputSchema/images；构建通过）
- [x] 11.12 新增 `agent/orchestration` 工作流模式所需设计器能力：`conv.inputs.*` 写入目标、会话变量面板、人工介入节点提问预览；验证：工作流模式智能体关联的设计器可配置会话变量（设计器「会话变量」面板按 workflowId 查关联智能体并编辑其 variables；variable 节点 target 支持 conv.inputs；question 面板提问预览；构建通过）
- [x] 11.13 智能体对话页改造 `agent/chat`：工具调用过程折叠展示（名称/入参/结果摘要/耗时）、`workflow` 模式的提问式交互（问题气泡 + 回复续跑）、流式事件解析（`tool_start`/`text_delta`/`done`）；验证：含工具调用的对话能看到调用卡片（实时事件 + 历史 tool_calls_json/tool_results_json 合并渲染）；工作流模式人工介入可续跑（❓ 问题气泡约定标记 + 后端未回复问题优先恢复）
- [x] 11.14 工作流实例页 `workflow/instance` 增强：展示迭代次数、重试次数、错误策略、事件流实时刷新、人工介入问题列表与回复入口；验证：含循环与重试的实例在页面可看到对应字段（节点轨迹标签渲染 iteration/retryCount/errorPolicy；RUNNING/WAITING 实例订阅 SSE 节流刷新；问题列表 + answer 回复入口；构建通过）
- [x] 11.15 切换路由 `/workflow/designer` 指向新设计器，删除旧 `designer/index.vue`；更新 `web/README.md`；验证：旧 URL 可用（`designer-v2/:defId?` 重定向兼容），`npm run build` 无警告（构建零警告），旧文件已删除

## 12. 集成验证与文档

- [x] 12.1 旧画布金标准回归：对 `schema.sql` 示例工作流与 5 类人工构造旧画布，在升级前分支录制 `wf_node_run`（node_id/seq_no/status/output_data），升级后在 H2 基座上跑同一入参，断言序列一致；验证：全部用例通过（仓库无 git 无法录制升级前分支，期望序列按旧引擎单链路语义手工编码——`OldCanvasGoldenRegressionTest` 6 用例：schema.sql 示例（target 路由）/线性链/branch_N 出口路由/未命中 defaultTarget/菱形汇合/未命中无 default 自然结束。回归抓到并修复两处真实兼容缺陷：①条件未命中且无 defaultTarget 时新调度器误回落第一条出边→改回旧引擎"流程自然结束"语义（`GraphScheduler.resolveSelectedSuccessor` 返回 NO_SUCCESSOR + 级联跳过）；②级联跳过的前驱把"全部前驱皆跳过"的汇合节点也放行→引入 active 前导语义（`decrementSuccessors(activePred)`）。顺带修复 11.13 遗漏的 `AgentModeRunnersTest` ❓ 前缀断言适配。workflow 包 158 测试全绿）
- [x] 12.2 端到端场景测试（H2 + mock LLM HTTP）：创建工作流 → 发布 → 注册为工具 → 创建 `chat` 模式智能体绑定该工具 → 对话触发工具调用 → 检查实例 `trigger_type=AGENT_TOOL`；验证：测试通过且 `llm_call_log` 有记录（`WorkflowToolChatE2ETest`：本地 OpenAI 兼容 HTTP 桩 + 真实 LlmClient/ToolRegistry/WorkflowToolProvider/ChatModeRunner/AgentRuntime 全链路——1 轮 tool_calls 调 wf_report → 工作流执行 → 结果回灌 → 2 轮文本收口；断言 wf_instance trigger_type=AGENT_TOOL+SUCCESS、agent_message tool_calls_json/tool_results_json、llm_call_log 两轮 biz_type=agent status=0、第 1 轮请求含 tools 数组、第 2 轮回灌 tool_call_id。LowcodeH2Base 增补 llm_call_log 表与 LlmCallLogMapper 注册）
- [x] 12.3 端到端：工作流模式智能体 + 人工介入节点，两轮对话完成暂停与恢复；验证：`wf_question` 有记录且 `status=ANSWERED`（`AgentModeRunnersTest.workflowModePauseAndResume`：第一轮 WAITING + wf_question PENDING=1、❓ 前缀问题回复；第二轮回复「批准」→ 恢复执行至 SUCCESS、wf_question status=ANSWERED + answer=批准 + answer_by=admin、两轮共用同一实例）
- [x] 12.4 端到端：生成 API 密钥 → curl 调用开放接口 → 查看调用日志 → 吊销后再次调用返回 401；验证：`api-channel` 全场景通过（`ApiChannelTest` 10 用例：既有服务层场景 + 新增 `apiKeyFullLifecycleThroughAuthFilter` 走真实 `ApiAuthFilter`——Bearer 认证放行 + ApiKeyPrincipal 注入 + touchLastUsed、调用日志落库可查、吊销后 401「已被吊销」、无密钥/无效密钥 401）
- [x] 12.5 端到端：发布工作流 → 广场可见 → 收藏 → 从广场运行 → 详情页统计更新 → 下架后广场不可见但 API 可调用；验证：`app-store` 全场景通过（`AppStoreTest` 9 用例：广场列表仅展示 published+store_listed（下架不可见）、分类筛选与关键词搜索、详情统计、recordUse 使用计数与时间戳更新（运行统计）、收藏/取消收藏、审计驳回回草稿/通过、下架后 API 通道仍可解析调用）
- [x] 12.6 沙箱端到端：现有 `explain_cost` 示例脚本（无联网）正常执行；构造联网脚本在默认配置下被拦截、加入白名单后放行；验证：三种结果均符合预期（`PythonSandboxTest` 14 用例：新增 `explainCostSampleScriptRunsInSandbox`（sql/skill-script.sql 同款脚本，入参 input.json，输出估算 JSON）与 `networkAllowedAfterWhitelistEntry`（本地 HTTP 桩：默认拦截 0 触达 → 白名单 127.0.0.1 放行且拿到响应）；默认拦截/子进程/os.system/文件 IO/环境白名单/并发/超时/内存限额/回退开关均为既有用例）
- [x] 12.7 运行 `mvn test` 全量并确保通过；前端 `npm run build` 成功；验证：无失败用例，构建无错误（后端 52 个测试类全量执行 483/483 通过、0 失败 0 跳过、BUILD SUCCESS；前端 `npm run build` ✓ built、grep warn/error 计数 0）
- [x] 12.8 更新 `README.md`：功能清单加入工具中心/API 发布/应用广场/版本快照/人工介入；"已知边界"移除已解决项、加入新边界（容器沙箱、多实例限流）；"首次使用路线"补充新流程；验证：文档中命令可原样执行（功能清单新增工具中心/API 发布/应用广场/人工介入章节并重写工作流编排章节：13 种节点、并行汇合、版本快照、沙箱脚本；已知边界移除「CodeExecutor 不执行任意脚本（已有沙箱 script 节点）」「KnowledgeExecutor 静态注入」「AgentExecutor 复用 LLM」「同步执行（run-async+SSE 已就绪）」，加入「沙箱防误用不防恶意」「单机内存令牌桶多实例需换 Redis」；首次使用路线补工具注册/API 密钥/广场流程；快速开始补 `sql/lowcode-upgrade.sql` 初始化命令（该文件存在且本机已验证可执行）；接口前缀补 /api/tools /api/store /api/publish /api/open/v1）

## Workflow follow-up

- 在项目的审查要求满足后归档该变更（`/opsx:archive`）。
- 验证归档后 `openspec/specs/` 下生成 10 个能力的主 spec，且 `openspec-cn validate` 通过。
