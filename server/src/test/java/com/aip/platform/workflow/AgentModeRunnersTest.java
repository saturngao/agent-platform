package com.aip.platform.workflow;

import com.aip.platform.agent.dto.AgentReplyDTO;
import com.aip.platform.agent.entity.AgentConversation;
import com.aip.platform.agent.entity.AgentDefinition;
import com.aip.platform.agent.entity.AgentMessage;
import com.aip.platform.agent.mapper.AgentConversationMapper;
import com.aip.platform.agent.mapper.AgentMessageMapper;
import com.aip.platform.agent.runtime.AgentRuntime;
import com.aip.platform.agent.runtime.AgentSnapshot;
import com.aip.platform.agent.runtime.ChatModeRunner;
import com.aip.platform.agent.runtime.ConversationState;
import com.aip.platform.agent.runtime.NativeToolCallStrategy;
import com.aip.platform.agent.runtime.PromptToolCallStrategy;
import com.aip.platform.agent.runtime.WorkflowModeRunner;
import com.aip.platform.llm.client.LlmClient;
import com.aip.platform.llm.client.LlmMessage;
import com.aip.platform.llm.client.LlmResponse;
import com.aip.platform.llm.client.LlmToolCall;
import com.aip.platform.llm.client.ToolSpec;
import com.aip.platform.llm.entity.LlmModel;
import com.aip.platform.tools.core.ToolHandle;
import com.aip.platform.tools.core.ToolRegistry;
import com.aip.platform.workflow.dto.GraphDef;
import com.aip.platform.workflow.dto.GraphEdge;
import com.aip.platform.workflow.dto.GraphNode;
import com.aip.platform.workflow.engine.GraphSchedulerRegistry;
import com.aip.platform.workflow.engine.WorkflowEngine;
import com.aip.platform.workflow.engine.WorkflowEventBus;
import com.aip.platform.workflow.engine.executor.EndExecutor;
import com.aip.platform.workflow.engine.executor.QuestionExecutor;
import com.aip.platform.workflow.engine.executor.StartExecutor;
import com.aip.platform.workflow.entity.WfDefinition;
import com.aip.platform.workflow.mapper.WfInstanceMapper;
import com.aip.platform.workflow.mapper.WfQuestionMapper;
import com.aip.platform.workflow.snapshot.SnapshotResolver;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 任务组 7.4/7.5 验收（orchestration spec chat 与工作流模式）：
 * 7.4 ChatModeRunner：系统提示词（技能注入）→ 循环 → 消息持久化（tool_calls_json）
 *      / 知识检索注入 / 会话变量渲染与持久化
 * 7.5 WorkflowModeRunner：消息作入参运行快照 / WAITING 问题作为回复 /
 *      未回复问题优先恢复 / 失败消息记录
 */
class AgentModeRunnersTest extends LowcodeH2Base {

    private final ObjectMapper mapper = new ObjectMapper();

    private AgentMessageMapper messageMapper;
    private AgentConversationMapper conversationMapper;
    private WfInstanceMapper instanceMapper;
    private WfQuestionMapper questionMapper;
    private LlmModel model;

    @BeforeEach
    void initRunners() {
        messageMapper = session.getMapper(AgentMessageMapper.class);
        conversationMapper = session.getMapper(AgentConversationMapper.class);
        instanceMapper = session.getMapper(WfInstanceMapper.class);
        questionMapper = session.getMapper(WfQuestionMapper.class);
        model = new LlmModel();
        model.setModelId(1L);
        model.setModelName("runner-model");
        model.setSupportTool(1);
    }

    /** 脚本化 LlmClient：覆写 chat 7 参重载按脚本顺序回放 */
    static class ScriptedLlmClient extends LlmClient {
        final List<LlmResponse> script;
        final List<List<LlmMessage>> sentMessages = new ArrayList<>();
        int index = 0;

        ScriptedLlmClient(List<LlmResponse> script) {
            super(new ObjectMapper(), null, null);
            this.script = script;
        }

        @Override
        public LlmResponse chat(LlmModel model, List<LlmMessage> messages, List<ToolSpec> tools,
                                Double temperature, Integer maxTokens, String bizType, String bizId) {
            sentMessages.add(new ArrayList<>(messages));
            return script.get(Math.min(index++, script.size() - 1));
        }
    }

    /** ChatModeRunner 构造（技能与知识检索传 null 服务 → 注入跳过） */
    private ChatModeRunner chatRunner(ScriptedLlmClient client, ToolRegistry registry) {
        AgentRuntime runtime = new AgentRuntime(client, mapper, 3);
        return new ChatModeRunner(
                messageMapper, conversationMapper, registry, client, mapper,
                null, null, runtime,
                new NativeToolCallStrategy(client),
                new PromptToolCallStrategy(client, mapper));
    }

    private AgentSnapshot snapshot(String toolsJson) {
        AgentSnapshot snapshot = new AgentSnapshot();
        snapshot.setAgentId(7L);
        snapshot.setSystemPrompt("你是周报助手");
        snapshot.setToolsJson(toolsJson);
        return snapshot;
    }

    private AgentConversation insertConversation(Long agentId) {
        AgentConversation conv = new AgentConversation();
        conv.setAgentId(agentId);
        conv.setUserId(1L);
        conv.setTitle("测试会话");
        conv.setMessageCount(0);
        conv.setStatus(AgentConversation.STATUS_NORMAL);
        conv.setCreateTime(LocalDateTime.now());
        conv.setUpdateTime(LocalDateTime.now());
        conversationMapper.insert(conv);
        return conv;
    }

    private void insertUserMessage(Long convId, String content) {
        AgentMessage msg = new AgentMessage();
        msg.setConvId(convId);
        msg.setRole(AgentMessage.ROLE_USER);
        msg.setContent(content);
        msg.setTokens(0);
        msg.setCostMs(0);
        msg.setStatus(AgentMessage.STATUS_NORMAL);
        msg.setCreateTime(LocalDateTime.now());
        messageMapper.insert(msg);
    }

    private long insertToolRow(String code, int status) {
        exec("INSERT INTO tool_definition (tool_code, tool_name, tool_type, description, input_schema, "
                + "config_json, status, del_flag) VALUES ('" + code + "', '回显', 'CUSTOM_HTTP', "
                + "'回显工具', '{\"type\":\"object\",\"required\":[\"text\"],"
                + "\"properties\":{\"text\":{\"type\":\"string\"}}}', "
                + "'{\"url\":\"http://127.0.0.1:9/x\"}', " + status + ", 0)");
        return count("SELECT MAX(tool_id) FROM tool_definition");
    }

    // ============================ 7.4 ChatModeRunner ============================

    @Test
    void chatModePersistsToolCallRecords() {
        long toolId = insertToolRow("chat_echo", 0);
        // 脚本：请求工具 → 最终答案（native 模式）
        ScriptedLlmClient client = new ScriptedLlmClient(List.of(
                LlmResponse.builder().success(true).content("")
                        .finishReason("tool_calls")
                        .toolCalls(List.of(LlmToolCall.of("c1", "chat_echo", "{\"text\":\"周报\"}"))).build(),
                LlmResponse.builder().success(true).content("工具已执行完毕")
                        .totalTokens(88).costMs(12).build()));
        ToolRegistry registry = new ToolRegistry(toolMapper(), List.of(httpProvider()), mapper);
        ChatModeRunner runner = chatRunner(client, registry);
        AgentConversation conv = insertConversation(7L);
        insertUserMessage(conv.getConvId(), "帮我整理周报");

        AgentReplyDTO dto = runner.run(snapshot("[" + toolId + "]"), model, conv,
                "帮我整理周报", new ConversationState(mapper), null);

        assertTrue(dto.getSuccess(), String.valueOf(dto.getErrorMsg()));
        assertEquals("工具已执行完毕", dto.getContent());
        // 助手消息携带工具调用记录（spec: Message records show tool calls）
        AgentMessage reply = messageMapper.selectById(dto.getMessageId());
        assertNotNull(reply.getToolCallsJson());
        assertTrue(reply.getToolCallsJson().contains("chat_echo"), reply.getToolCallsJson());
        assertNotNull(reply.getToolResultsJson());
        // 发给模型的消息包含历史（用户消息在 sendMessages 第一轮里）
        assertTrue(client.sentMessages.get(0).size() >= 2);
        // 消息数 +2
        assertEquals(2, count("SELECT message_count FROM agent_conversation WHERE conv_id="
                + conv.getConvId()));
    }

    @Test
    void chatModeFallsBackToPromptStrategy() {
        // 模型未标记 support_tool → 降级策略（```tool 协议）
        model.setSupportTool(0);
        long toolId = insertToolRow("fb_echo", 0);
        ScriptedLlmClient client = new ScriptedLlmClient(List.of(
                LlmResponse.builder().success(true).content(
                        "```tool\n{\"tool\":\"fb_echo\",\"args\":{\"text\":\"降级\"}}\n```").build(),
                LlmResponse.builder().success(true).content("降级完成").build()));
        ToolRegistry registry = new ToolRegistry(toolMapper(), List.of(httpProvider()), mapper);
        ChatModeRunner runner = chatRunner(client, registry);
        AgentConversation conv = insertConversation(7L);

        AgentReplyDTO dto = runner.run(snapshot("[" + toolId + "]"), model, conv,
                "测试降级", new ConversationState(mapper), null);

        assertTrue(dto.getSuccess(), String.valueOf(dto.getErrorMsg()));
        assertEquals("降级完成", dto.getContent());
        // 系统提示词被降级策略增强（含工具清单）
        String enhanced = String.valueOf(client.sentMessages.get(0).get(0).getContent());
        assertTrue(enhanced.contains("fb_echo"), enhanced);
        assertTrue(enhanced.contains("```tool"), enhanced);
    }

    @Test
    void chatModeFailedReplyPersisted() {
        // 模型调用失败：失败消息落库，DTO success=false
        ScriptedLlmClient client = new ScriptedLlmClient(List.of(
                LlmResponse.fail("模型网关 502")));
        ChatModeRunner runner = chatRunner(client,
                new ToolRegistry(toolMapper(), List.of(), mapper));
        AgentConversation conv = insertConversation(7L);

        AgentReplyDTO dto = runner.run(snapshot("[]"), model, conv,
                "你好", new ConversationState(mapper), null);

        assertFalse(dto.getSuccess());
        assertEquals("模型网关 502", dto.getErrorMsg());
        assertEquals(1, count("SELECT COUNT(1) FROM agent_message WHERE status="
                + AgentMessage.STATUS_FAIL));
        // 失败消息含错误原因（spec: Message records... 失败记录）
        assertTrue(queryValue("SELECT error_msg FROM agent_message WHERE status=1").contains("502"));
    }

    @Test
    void conversationVariablesPersistedAndRendered() {
        // 会话变量：默认值兜底 + 持久化回写（spec: Conversation variables）
        long toolId = insertToolRow("var_tool", 0);
        ScriptedLlmClient client = new ScriptedLlmClient(List.of(
                LlmResponse.builder().success(true).content("var-ok").build()));
        ToolRegistry registry = new ToolRegistry(toolMapper(), List.of(httpProvider()), mapper);
        ChatModeRunner runner = chatRunner(client, registry);
        AgentConversation conv = insertConversation(7L);

        // 变量定义：lang 默认 zh
        AgentSnapshot snap = snapshot("[" + toolId + "]");
        ConversationState state = ConversationState.load(mapper, conv);
        state.mergeDefaults("[{\"name\":\"lang\",\"type\":\"string\",\"defaultValue\":\"zh\"}]");
        AgentReplyDTO dto = runner.run(snap, model, conv, "你好", state, null);

        assertTrue(dto.getSuccess());
        // 变量持久化回写（variables_json 含默认值兜底结果）
        String vars = queryValue("SELECT variables_json FROM agent_conversation WHERE conv_id="
                + conv.getConvId());
        assertTrue(vars != null && vars.contains("lang"), String.valueOf(vars));

        // 另一会话 C2：topic 仍为默认（spec: Variables persisted per conversation）
        AgentConversation conv2 = insertConversation(7L);
        ConversationState state2 = ConversationState.load(mapper, conv2);
        state2.mergeDefaults("[{\"name\":\"lang\",\"type\":\"string\",\"defaultValue\":\"zh\"}]");
        assertEquals("zh", state2.get("lang"));
        state2.set("topic", "周报");
        assertEquals("周报", state2.get("topic"));
        // 渲染 conv.inputs.xxx
        assertEquals("zh:周报", state2.render("{{conv.inputs.lang}}:{{conv.inputs.topic}}"));
        // 原样保留未知占位符
        assertEquals("{{conv.inputs.unknown}}", state2.render("{{conv.inputs.unknown}}"));
    }

    @Test
    void knowledgeContextInjectedAsSystemMessage() {
        // 知识检索注入（spec: Knowledge retrieval in chat）：通过注入 mock 服务的 runner
        long toolId = insertToolRow("k_tool", 0);
        ScriptedLlmClient client = new ScriptedLlmClient(List.of(
                LlmResponse.builder().success(true).content("k-ok").build()));
        ToolRegistry registry = new ToolRegistry(toolMapper(), List.of(httpProvider()), mapper);
        com.aip.platform.knowledge.service.IKnowledgeSearchService knowledge =
                org.mockito.Mockito.mock(com.aip.platform.knowledge.service.IKnowledgeSearchService.class);
        org.mockito.Mockito.when(knowledge.buildContext(org.mockito.ArgumentMatchers.anyList(),
                        org.mockito.ArgumentMatchers.eq("退款政策"), org.mockito.ArgumentMatchers.isNull(),
                        org.mockito.ArgumentMatchers.anyInt()))
                .thenReturn("退款政策片段：7 天无理由");
        AgentRuntime runtime = new AgentRuntime(client, mapper, 3);
        ChatModeRunner runner = new ChatModeRunner(messageMapper, conversationMapper, registry,
                client, mapper, null, knowledge, runtime,
                new NativeToolCallStrategy(client), new PromptToolCallStrategy(client, mapper));
        AgentConversation conv = insertConversation(7L);
        insertUserMessage(conv.getConvId(), "退款政策");
        AgentSnapshot snap = snapshot("[" + toolId + "]");
        snap.setKnowledgeIds("1");

        AgentReplyDTO dto = runner.run(snap, model, conv, "退款政策",
                new ConversationState(mapper), null);

        assertTrue(dto.getSuccess());
        String second = String.valueOf(client.sentMessages.get(0).get(1).getContent());
        assertTrue(second.contains("退款政策片段"), second);
        assertTrue(second.contains("知识库"), second);
    }

    // ============================ 7.5 WorkflowModeRunner ============================

    /** Start→End（outputTemplate 引用 {{q}}）工作流并发布 */
    private WfDefinition insertPublishedSimpleWf(String outputTemplate) throws Exception {
        GraphDef graph = new GraphDef();
        graph.setNodes(List.of(
                node("start_1", "start", "开始", java.util.Map.of()),
                node("end_1", "end", "结束", java.util.Map.of("outputTemplate", outputTemplate))));
        graph.setEdges(List.of(edge("e1", "start_1", "end_1")));
        return insertPublishedWf("WF_MODE_SIMPLE", graph);
    }

    /** Start→Question→End 工作流并发布 */
    private WfDefinition insertPublishedQuestionWf() throws Exception {
        GraphDef graph = new GraphDef();
        graph.setNodes(List.of(
                node("start_1", "start", "开始", java.util.Map.of()),
                node("ask_1", "question", "确认", java.util.Map.of("question", "需要确认的信息？")),
                node("end_1", "end", "结束", java.util.Map.of("outputTemplate", "结果:{{ask_1.output}}"))));
        graph.setEdges(List.of(
                edge("e1", "start_1", "ask_1"), edge("e2", "ask_1", "end_1")));
        return insertPublishedWf("WF_MODE_QA", graph);
    }

    private WfDefinition insertPublishedWf(String code, GraphDef graph) throws Exception {
        com.aip.platform.workflow.entity.WfDefinition def = new com.aip.platform.workflow.entity.WfDefinition();
        def.setDefCode(code);
        def.setDefName(code);
        def.setGraphJson(mapper.writeValueAsString(graph));
        def.setVersion(0);
        def.setStatus(com.aip.platform.workflow.entity.WfDefinition.STATUS_DRAFT);
        def.setPublished(0);
        def.setDeptId(1L);
        session.getMapper(com.aip.platform.workflow.mapper.WfDefinitionMapper.class).insert(def);
        exec("INSERT INTO wf_definition_version (def_id, version, graph_json, publish_by, "
                + "publish_time, create_time) VALUES (" + def.getDefId()
                + ", 1, '" + def.getGraphJson().replace("'", "''") + "', 'admin', NOW(), NOW())");
        exec("UPDATE wf_definition SET published_version = 1, published = 1 WHERE def_id = " + def.getDefId());
        def.setPublishedVersion(1);
        return def;
    }

    private GraphNode node(String id, String type, String name, java.util.Map<String, Object> data) {
        GraphNode n = new GraphNode();
        n.setId(id);
        n.setType(type);
        n.setName(name);
        n.setData(data);
        return n;
    }

    private GraphEdge edge(String id, String source, String target) {
        GraphEdge e = new GraphEdge();
        e.setId(id);
        e.setSource(source);
        e.setTarget(target);
        return e;
    }

    /** 直连引擎（Start/End/Question 三执行器）经 ObjectProvider 桩 */
    private WorkflowEngine buildEngine() {
        List<com.aip.platform.workflow.engine.NodeExecutor> executors = List.of(
                new StartExecutor(), new EndExecutor(), new QuestionExecutor(questionMapper));
        WorkflowEngine engine = new WorkflowEngine(mapper, executors, instanceMapper,
                session.getMapper(com.aip.platform.workflow.mapper.WfNodeRunMapper.class),
                Runnable::run, new GraphSchedulerRegistry(), new WorkflowEventBus(),
                0L, 0, 1000L);
        return engine;
    }

    /** WorkflowModeRunner 构造（engineProvider 包真实引擎） */
    private WorkflowModeRunner wfRunner(WorkflowEngine engine) {
        SnapshotResolver resolver = new SnapshotResolver(
                session.getMapper(com.aip.platform.workflow.mapper.WfDefinitionMapper.class),
                session.getMapper(com.aip.platform.workflow.mapper.WfDefinitionVersionMapper.class),
                session.getMapper(com.aip.platform.agent.mapper.AgentDefinitionMapper.class),
                session.getMapper(com.aip.platform.agent.mapper.AgentDefinitionVersionMapper.class),
                mapper);
        ObjectProvider<WorkflowEngine> provider = new ObjectProvider<>() {
            @Override
            public WorkflowEngine getObject() {
                return engine;
            }

            @Override
            public WorkflowEngine getObject(Object... args) {
                return engine;
            }

            @Override
            public WorkflowEngine getIfAvailable() {
                return engine;
            }

            @Override
            public WorkflowEngine getIfUnique() {
                return engine;
            }
        };
        return new WorkflowModeRunner(resolver, provider, instanceMapper, questionMapper,
                messageMapper, conversationMapper, mapper);
    }

    private AgentSnapshot wfSnapshot(Long workflowId) {
        AgentSnapshot snap = new AgentSnapshot();
        snap.setAgentId(7L);
        snap.setMode(AgentDefinition.MODE_WORKFLOW);
        snap.setWorkflowId(workflowId);
        return snap;
    }

    @Test
    void workflowModeRunsPerMessage() throws Exception {
        // spec: Run workflow per message —— 用户消息作为入参，输出作为回复
        WfDefinition def = insertPublishedSimpleWf("echo:{{q}}");
        WorkflowModeRunner runner = wfRunner(buildEngine());
        AgentConversation conv = insertConversation(7L);
        insertUserMessage(conv.getConvId(), "周报数据");

        AgentReplyDTO dto = runner.run(wfSnapshot(def.getDefId()), conv, "周报数据",
                new ConversationState(mapper));

        assertTrue(dto.getSuccess(), String.valueOf(dto.getErrorMsg()));
        // 输出（JSON 字符串字面量形态）作为回复
        assertEquals("echo:周报数据", textOutput(dto.getContent()));
        // 实例记录 biz_no=agent:convId，触发类型 AGENT_TOOL
        assertEquals(1, count("SELECT COUNT(1) FROM wf_instance WHERE biz_no='agent:" + conv.getConvId()
                + "' AND trigger_type='AGENT_TOOL'"));
        // 助手消息已落库
        assertEquals(1, count("SELECT COUNT(1) FROM agent_message WHERE conv_id=" + conv.getConvId()
                + " AND role='assistant' AND status=0"));
    }

    @Test
    void workflowModeVariablesPassedAsParams() throws Exception {
        // 会话变量随入参透传（{{conv.inputs.topic}} 可用）
        WfDefinition def = insertPublishedSimpleWf("t:{{conv.inputs.topic}}");
        WorkflowModeRunner runner = wfRunner(buildEngine());
        AgentConversation conv = insertConversation(7L);
        ConversationState state = new ConversationState(mapper);
        state.set("topic", "季度报告");

        AgentReplyDTO dto = runner.run(wfSnapshot(def.getDefId()), conv, "生成",
                state);

        assertTrue(dto.getSuccess(), String.valueOf(dto.getErrorMsg()));
        assertEquals("t:季度报告", textOutput(dto.getContent()));
    }

    @Test
    void workflowModePauseAndResume() throws Exception {
        // spec: Workflow pauses for input —— 问题作为回复；下一条消息作为回复恢复
        WfDefinition def = insertPublishedQuestionWf();
        WorkflowEngine engine = buildEngine();
        // question 恢复需要 WfQuestionServiceImpl 同款引擎（resumeInstance 走调度器注册表）
        WorkflowModeRunner runner = wfRunner(engine);
        AgentConversation conv = insertConversation(7L);

        // 第一轮：WAITING，问题作为回复
        AgentReplyDTO first = runner.run(wfSnapshot(def.getDefId()), conv, "开始处理",
                new ConversationState(mapper));
        assertTrue(first.getSuccess());
        // 11.13 约定：WAITING 问题回复带 "❓ " 前缀，对话页据此渲染问题气泡
        assertEquals("❓ 需要确认的信息？", first.getContent());
        assertEquals(1, count("SELECT COUNT(1) FROM wf_question WHERE status='PENDING'"));

        // 第二轮：用户回复 → 恢复执行至 SUCCESS，输出为结束节点模板
        AgentReplyDTO second = runner.run(wfSnapshot(def.getDefId()), conv, "批准",
                new ConversationState(mapper));
        assertTrue(second.getSuccess(), String.valueOf(second.getErrorMsg()));
        assertEquals("结果:批准", textOutput(second.getContent()));
        assertEquals("ANSWERED", queryValue("SELECT status FROM wf_question"));
        // 12.3：人工回复内容与回复人留痕
        assertEquals("批准", queryValue("SELECT answer FROM wf_question"));
        assertEquals("admin", queryValue("SELECT answer_by FROM wf_question"));
        // 两轮共用同一实例（未启动新运行）
        assertEquals(1, count("SELECT COUNT(1) FROM wf_instance WHERE biz_no='agent:" + conv.getConvId() + "'"));
    }

    @Test
    void workflowModeFailureRecorded() {
        // spec: Workflow fails —— 失败提示 + 消息状态失败 + 错误原因
        // 关联不存在的工作流 → resolveWorkflow 抛"流程定义不存在"
        WorkflowModeRunner runner = wfRunner(buildEngine());
        AgentConversation conv = insertConversation(7L);

        AgentReplyDTO dto = runner.run(wfSnapshot(9999L), conv, "你好",
                new ConversationState(mapper));

        assertFalse(dto.getSuccess());
        assertTrue(dto.getErrorMsg().contains("不存在"));
        assertEquals(1, count("SELECT COUNT(1) FROM agent_message WHERE status="
                + AgentMessage.STATUS_FAIL + " AND conv_id=" + conv.getConvId()));
        assertTrue(queryValue("SELECT error_msg FROM agent_message WHERE conv_id=" + conv.getConvId()
                + " AND status=1").contains("不存在"));
    }

    // ============================ 7.8 CRUD 扩展字段持久化 ============================

    @Test
    void agentCrudExtendedFieldsPersisted() {
        // 7.8：mode / workflowId / 结构化 tools_json / variables / use_count 持久化
        AgentDefinition agent = new AgentDefinition();
        agent.setAgentCode("AG_EXT");
        agent.setAgentName("扩展字段智能体");
        agent.setMode(AgentDefinition.MODE_WORKFLOW);
        agent.setWorkflowId(42L);
        agent.setToolsJson("[5,6,7]");
        agent.setVariables("[{\"name\":\"topic\",\"type\":\"string\",\"defaultValue\":\"周报\"}]");
        agent.setUseCount(3);
        session.getMapper(com.aip.platform.agent.mapper.AgentDefinitionMapper.class).insert(agent);
        session.clearCache();

        AgentDefinition loaded = session.getMapper(
                com.aip.platform.agent.mapper.AgentDefinitionMapper.class)
                .selectById(agent.getAgentId());
        assertEquals(AgentDefinition.MODE_WORKFLOW, loaded.getMode());
        assertEquals(42L, loaded.getWorkflowId());
        assertEquals("[5,6,7]", loaded.getToolsJson());
        assertEquals(3, loaded.getUseCount());

        // 结构化 tools_json 解析（resolveForAgent 数字数组形态兼容已由 ToolsRegistryTest 覆盖）
        try {
            List<Object> tools = mapper.readValue(loaded.getToolsJson(),
                    mapper.getTypeFactory().constructCollectionType(List.class, Object.class));
            assertEquals(3, tools.size());
        } catch (Exception e) {
            throw new RuntimeException(e);
        }

        // 会话变量定义解析（mergeDefaults）
        ConversationState state = new ConversationState(mapper);
        state.mergeDefaults(loaded.getVariables());
        assertEquals("周报", state.get("topic"));
    }

    // ============================ 工具 ============================

    private com.aip.platform.tools.mapper.ToolDefinitionMapper toolMapper() {
        return session.getMapper(com.aip.platform.tools.mapper.ToolDefinitionMapper.class);
    }

    private com.aip.platform.tools.core.HttpPluginToolProvider httpProvider() {
        return new com.aip.platform.tools.core.HttpPluginToolProvider(mapper);
    }

    /** 引擎输出是 JSON 字符串字面量（"echo:x" 带引号）——还原为纯文本 */
    private String textOutput(String raw) {
        if (raw == null) {
            return null;
        }
        String text = raw.trim();
        try {
            Object parsed = mapper.readValue(text, Object.class);
            if (parsed instanceof String s) {
                return s;
            }
        } catch (Exception ignored) {
            // 非 JSON 直接返回原文
        }
        return raw;
    }
}
