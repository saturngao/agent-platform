package com.aip.platform.workflow;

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
import com.aip.platform.llm.client.LlmClient;
import com.aip.platform.llm.entity.LlmModel;
import com.aip.platform.llm.service.impl.LlmCallLogServiceImpl;
import com.aip.platform.llm.service.impl.LlmModelServiceImpl;
import com.aip.platform.tools.core.ToolRegistry;
import com.aip.platform.tools.core.WorkflowToolProvider;
import com.aip.platform.workflow.snapshot.SnapshotResolver;
import com.aip.platform.tools.entity.ToolDefinition;
import com.aip.platform.tools.mapper.ToolDefinitionMapper;
import com.aip.platform.tools.service.impl.ToolDefinitionServiceImpl;
import com.aip.platform.workflow.dto.GraphDef;
import com.aip.platform.workflow.dto.GraphEdge;
import com.aip.platform.workflow.dto.GraphNode;
import com.aip.platform.workflow.engine.GraphSchedulerRegistry;
import com.aip.platform.workflow.engine.NodeExecutor;
import com.aip.platform.workflow.engine.WorkflowEngine;
import com.aip.platform.workflow.engine.WorkflowEventBus;
import com.aip.platform.workflow.engine.executor.EndExecutor;
import com.aip.platform.workflow.engine.executor.StartExecutor;
import com.aip.platform.workflow.entity.WfDefinition;
import com.aip.platform.workflow.mapper.WfDefinitionMapper;
import com.aip.platform.workflow.mapper.WfDefinitionVersionMapper;
import com.aip.platform.workflow.mapper.WfInstanceMapper;
import com.aip.platform.workflow.mapper.WfNodeRunMapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 任务 12.2 验收：端到端——创建工作流 → 发布 → 注册为工具 → 创建 chat 模式智能体绑定该工具
 * → 对话触发工具调用 → 检查实例 trigger_type=AGENT_TOOL，且 llm_call_log 有记录。
 *
 * <p>真实链路装配（H2 基座 + 本地 OpenAI 兼容 HTTP 桩）：
 * LlmClient（真 HTTP + 调用日志落库）/ ToolRegistry + WorkflowToolProvider（真引擎执行快照）/
 * ChatModeRunner + AgentRuntime（native tool-calling 循环）。</p>
 */
class WorkflowToolChatE2ETest extends LowcodeH2Base {

    private final ObjectMapper mapper = new ObjectMapper();

    private HttpServer stubServer;
    private final List<String> stubBodies = new CopyOnWriteArrayList<>();

    // OpenAI 兼容桩响应：第 1 轮请求工具 wf_report；第 2 轮输出最终答案
    private static final String TOOL_CALL_RESP =
            "{\"model\":\"mock-llm\",\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\"\","
                    + "\"tool_calls\":[{\"id\":\"call_1\",\"type\":\"function\",\"function\":"
                    + "{\"name\":\"wf_report\",\"arguments\":\"{\\\"q\\\":\\\"周报数据\\\"}\"}}]},"
                    + "\"finish_reason\":\"tool_calls\"}],"
                    + "\"usage\":{\"prompt_tokens\":10,\"completion_tokens\":5,\"total_tokens\":15}}";

    private static final String FINAL_TEXT_RESP =
            "{\"model\":\"mock-llm\",\"choices\":[{\"message\":{\"role\":\"assistant\","
                    + "\"content\":\"周报已生成完毕\"},\"finish_reason\":\"stop\"}],"
                    + "\"usage\":{\"prompt_tokens\":20,\"completion_tokens\":8,\"total_tokens\":28}}";

    @BeforeEach
    void startStub() throws Exception {
        AtomicInteger rounds = new AtomicInteger();
        stubServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        stubServer.createContext("/", exchange -> {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            stubBodies.add(body);
            byte[] bytes = (rounds.getAndIncrement() == 0 ? TOOL_CALL_RESP : FINAL_TEXT_RESP)
                    .getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });
        stubServer.start();
    }

    @AfterEach
    void stopStub() {
        if (stubServer != null) {
            stubServer.stop(0);
        }
    }

    @Test
    void chatAgentTriggersWorkflowToolEndToEnd() throws Exception {
        int port = stubServer.getAddress().getPort();

        // ===== 1. 模型（指向本地 OpenAI 兼容桩）=====
        exec("INSERT INTO llm_model (provider_id, model_code, model_name, model_type, endpoint, api_key, "
                + "model_name_id, temperature, top_p, max_tokens, timeout_ms, support_stream, support_json, "
                + "support_tool, support_vision, is_default, status) VALUES "
                + "(1, 'mock-llm', 'Mock模型', 'CHAT', 'http://127.0.0.1:" + port + "/v1', 'test-key', "
                + "'mock-llm', 0.7, 1.0, 1024, 10000, 1, 1, 1, 0, 1, 0)");
        long modelId = count("SELECT MAX(model_id) FROM llm_model");

        // ===== 2. 真实 LlmClient（HTTP 桩 + 调用日志同步落库）=====
        LlmModelServiceImpl modelService = new LlmModelServiceImpl();
        injectBaseMapper(modelService, com.aip.platform.llm.mapper.LlmModelMapper.class);
        LlmCallLogServiceImpl callLogService = new LlmCallLogServiceImpl(Runnable::run);
        injectBaseMapper(callLogService, com.aip.platform.llm.mapper.LlmCallLogMapper.class);
        LlmClient llmClient = new LlmClient(mapper, modelService, callLogService);
        LlmModel model = llmClient.getOrLoadModel(modelId);
        assertEquals("mock-llm", model.getModelCode());

        // ===== 3. 创建工作流并发布（start → end：输出 {"echo":"{{q}}"}）=====
        GraphDef graph = new GraphDef();
        graph.setNodes(List.of(
                nodeOf("start_1", "start", "开始", Map.of()),
                nodeOf("end_1", "end", "结束", Map.of("outputTemplate", "{\"echo\":\"{{q}}\"}"))));
        graph.setEdges(List.of(edgeOf("e1", "start_1", "end_1")));
        WfDefinition def = new WfDefinition();
        def.setDefCode("WF_E2E_REPORT");
        def.setDefName("周报工作流");
        def.setGraphJson(mapper.writeValueAsString(graph));
        def.setVersion(0);
        def.setStatus(WfDefinition.STATUS_DRAFT);
        def.setPublished(0);
        def.setDeptId(1L);
        session.getMapper(WfDefinitionMapper.class).insert(def);
        String inputSchema = "{\"type\":\"object\",\"required\":[\"q\"],"
                + "\"properties\":{\"q\":{\"type\":\"string\",\"description\":\"查询内容\"}}}";
        exec("INSERT INTO wf_definition_version (def_id, version, graph_json, input_schema, publish_by, "
                + "publish_time, create_time) VALUES (" + def.getDefId() + ", 1, '"
                + def.getGraphJson().replace("'", "''") + "', '"
                + inputSchema.replace("'", "''") + "', 'admin', NOW(), NOW())");
        exec("UPDATE wf_definition SET published_version = 1, published = 1 WHERE def_id = "
                + def.getDefId());

        // ===== 4. 注册为工具 =====
        ToolDefinitionMapper toolMapper = session.getMapper(ToolDefinitionMapper.class);
        SnapshotResolver snapshotResolver = new SnapshotResolver(
                session.getMapper(WfDefinitionMapper.class),
                session.getMapper(WfDefinitionVersionMapper.class),
                session.getMapper(com.aip.platform.agent.mapper.AgentDefinitionMapper.class),
                session.getMapper(com.aip.platform.agent.mapper.AgentDefinitionVersionMapper.class),
                mapper);
        WorkflowEngine engine = new WorkflowEngine(mapper,
                List.of(new StartExecutor(), new EndExecutor()),
                session.getMapper(WfInstanceMapper.class),
                session.getMapper(WfNodeRunMapper.class),
                Runnable::run, new GraphSchedulerRegistry(), new WorkflowEventBus(),
                0L, 0, 1000L);
        ToolRegistry registry = new ToolRegistry(toolMapper,
                List.of(new WorkflowToolProvider(snapshotResolver, providerOf(engine), mapper)), mapper);
        ToolDefinitionServiceImpl toolService = new ToolDefinitionServiceImpl(
                registry, snapshotResolver, mapper);
        injectBaseMapper(toolService, ToolDefinitionMapper.class);

        ToolDefinition tool = new ToolDefinition();
        tool.setToolCode("wf_report");
        tool.setToolName("周报工具");
        tool.setToolType(ToolDefinition.TYPE_WORKFLOW);
        tool.setRefId(def.getDefId());
        tool.setDescription("生成周报的工作流工具");
        toolService.insertTool(tool);

        // ===== 5. 创建 chat 模式智能体绑定该工具 =====
        AgentDefinition agent = new AgentDefinition();
        agent.setAgentCode("AG_E2E_CHAT");
        agent.setAgentName("端到端智能体");
        agent.setMode(AgentDefinition.MODE_CHAT);
        agent.setModelId(modelId);
        agent.setSystemPrompt("你是周报助手，需要生成周报时调用工具");
        agent.setToolsJson("[" + tool.getToolId() + "]");
        agent.setStatus(1);
        session.getMapper(com.aip.platform.agent.mapper.AgentDefinitionMapper.class).insert(agent);

        // ===== 6. 对话触发工具调用 =====
        AgentMessageMapper messageMapper = session.getMapper(AgentMessageMapper.class);
        AgentConversationMapper conversationMapper = session.getMapper(AgentConversationMapper.class);
        AgentConversation conv = new AgentConversation();
        conv.setAgentId(agent.getAgentId());
        conv.setUserId(1L);
        conv.setTitle("端到端会话");
        conv.setMessageCount(0);
        conv.setStatus(AgentConversation.STATUS_NORMAL);
        conv.setCreateTime(LocalDateTime.now());
        conv.setUpdateTime(LocalDateTime.now());
        conversationMapper.insert(conv);

        AgentMessage userMsg = new AgentMessage();
        userMsg.setConvId(conv.getConvId());
        userMsg.setRole(AgentMessage.ROLE_USER);
        userMsg.setContent("请帮我生成周报");
        userMsg.setTokens(0);
        userMsg.setCostMs(0);
        userMsg.setStatus(AgentMessage.STATUS_NORMAL);
        userMsg.setCreateTime(LocalDateTime.now());
        messageMapper.insert(userMsg);

        AgentRuntime agentRuntime = new AgentRuntime(llmClient, mapper, 3);
        ChatModeRunner chatRunner = new ChatModeRunner(
                messageMapper, conversationMapper, registry, llmClient, mapper,
                null, null, agentRuntime,
                new NativeToolCallStrategy(llmClient),
                new PromptToolCallStrategy(llmClient, mapper));

        AgentSnapshot snapshot = AgentSnapshot.from(agent);
        com.aip.platform.agent.dto.AgentReplyDTO dto = chatRunner.run(
                snapshot, model, conv, "请帮我生成周报", new ConversationState(mapper), null);

        // ===== 7. 断言 =====
        assertTrue(dto.getSuccess(), "对话应成功：" + dto.getErrorMsg());
        assertEquals("周报已生成完毕", dto.getContent());

        // 工作流实例：AGENT_TOOL 触发 + SUCCESS + 输出回显入参
        assertEquals(1, count("SELECT COUNT(1) FROM wf_instance WHERE trigger_type='AGENT_TOOL'"));
        assertEquals("SUCCESS", queryValue("SELECT status FROM wf_instance WHERE trigger_type='AGENT_TOOL'"));
        assertTrue(queryValue("SELECT output_data FROM wf_instance WHERE trigger_type='AGENT_TOOL'")
                .contains("周报数据"));

        // 助手消息落库：tool_calls_json / tool_results_json 携带工作流工具记录
        String toolCalls = queryValue("SELECT tool_calls_json FROM agent_message WHERE conv_id="
                + conv.getConvId() + " AND role='assistant' AND status=0");
        assertTrue(toolCalls.contains("wf_report"), toolCalls);
        String toolResults = queryValue("SELECT tool_results_json FROM agent_message WHERE conv_id="
                + conv.getConvId() + " AND role='assistant' AND status=0");
        assertTrue(toolResults.contains("周报数据"), toolResults);

        // llm_call_log：两轮调用均落库，biz_type=agent，全部成功
        assertEquals(2, count("SELECT COUNT(1) FROM llm_call_log WHERE biz_type='agent' AND status=0"));
        // 第 1 轮请求体带 tools 数组（含 wf_report），第 2 轮回灌工具结果
        assertEquals(2, stubBodies.size());
        assertTrue(stubBodies.get(0).contains("wf_report"), "第 1 轮应携带工具定义");
        assertTrue(stubBodies.get(0).contains("tools"));
        assertTrue(stubBodies.get(1).contains("周报数据"), "第 2 轮应回灌工具结果");
        assertTrue(stubBodies.get(1).contains("tool_call_id"));
        // 调用日志记录了请求体（含工具清单）
        String loggedReq = queryValue("SELECT request_body FROM llm_call_log WHERE biz_type='agent' "
                + "AND request_body LIKE '%wf_report%'");
        assertTrue(loggedReq != null && loggedReq.contains("wf_report"));
    }

    // ==================== 工具 ====================

    private static org.springframework.beans.factory.ObjectProvider<WorkflowEngine> providerOf(
            WorkflowEngine engine) {
        return new org.springframework.beans.factory.ObjectProvider<>() {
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
    }

    /** ServiceImpl.baseMapper 为 Spring 注入字段，手动构造时反射补齐 */
    private void injectBaseMapper(Object service, Class<?> mapperClass) {
        try {
            java.lang.reflect.Field bm = com.baomidou.mybatisplus.extension.service.impl.ServiceImpl.class
                    .getDeclaredField("baseMapper");
            bm.setAccessible(true);
            bm.set(service, session.getMapper(mapperClass));
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private GraphNode nodeOf(String id, String type, String name, Map<String, Object> data) {
        GraphNode n = new GraphNode();
        n.setId(id);
        n.setType(type);
        n.setName(name);
        n.setData(data);
        return n;
    }

    private GraphEdge edgeOf(String id, String source, String target) {
        GraphEdge e = new GraphEdge();
        e.setId(id);
        e.setSource(source);
        e.setTarget(target);
        return e;
    }
}
