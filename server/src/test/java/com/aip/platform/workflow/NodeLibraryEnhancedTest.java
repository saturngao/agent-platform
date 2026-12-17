package com.aip.platform.workflow;

import com.aip.platform.common.BusinessException;
import com.aip.platform.llm.client.LlmMessage;
import com.aip.platform.llm.client.LlmResponse;
import com.aip.platform.skill.script.ScriptResult;
import com.aip.platform.skill.service.ISkillScriptService;
import com.aip.platform.tools.core.ToolHandle;
import com.aip.platform.tools.core.ToolProvider;
import com.aip.platform.tools.core.ToolRegistry;
import com.aip.platform.tools.entity.ToolDefinition;
import com.aip.platform.workflow.dto.GraphDef;
import com.aip.platform.workflow.dto.GraphEdge;
import com.aip.platform.workflow.dto.GraphNode;
import com.aip.platform.workflow.engine.GraphSchedulerRegistry;
import com.aip.platform.workflow.engine.NodeExecutor;
import com.aip.platform.workflow.engine.WorkflowEngine;
import com.aip.platform.workflow.engine.WorkflowEventBus;
import com.aip.platform.workflow.engine.executor.EndExecutor;
import com.aip.platform.workflow.engine.executor.HttpExecutor;
import com.aip.platform.workflow.engine.executor.LlmExecutor;
import com.aip.platform.workflow.engine.executor.ScriptExecutor;
import com.aip.platform.workflow.engine.executor.StartExecutor;
import com.aip.platform.workflow.engine.executor.ToolExecutor;
import com.aip.platform.workflow.entity.WfDefinition;
import com.aip.platform.workflow.entity.WfInstance;
import com.aip.platform.workflow.mapper.WfInstanceMapper;
import com.aip.platform.workflow.mapper.WfNodeRunMapper;
import com.aip.platform.workflow.mapper.WfQuestionMapper;
import com.aip.platform.workflow.snapshot.SnapshotResolver;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 任务组 4 验收（二）：LLM / HTTP / Script / Tool / Start 增强
 * 4.4 Tool（调用成功 / 参数校验失败 / 工具停用）
 * 4.7 Script（JSON 返回 / 非零退出 / 超时）
 * 4.9 LLM（结构化输出 Schema 校验失败 / 图片输入非视觉模型拒绝）
 * 4.10 HTTP（bearer / apiKey 头 / 非 2xx / JSON 解析）
 * 4.11 Start（缺必填拒绝 / 默认值填充）
 */
class NodeLibraryEnhancedTest extends LowcodeH2Base {

    private final ObjectMapper mapper = new ObjectMapper();

    private ISkillScriptService scriptService;
    private RecordingLlmTestClient llmStub;
    private WorkflowEngine engine;
    private HttpServer httpServer;
    private final AtomicReference<String> lastAuthorization = new AtomicReference<>();
    private final AtomicReference<String> lastApiKeyHeader = new AtomicReference<>();
    private final AtomicInteger hitCount = new AtomicInteger();

    @BeforeEach
    void initEnhanced() throws Exception {
        scriptService = mock(ISkillScriptService.class);
        // 本地 HTTP 桩服务（认证头捕获 + JSON 响应）
        httpServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        httpServer.createContext("/api", exchange -> {
            lastAuthorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            lastApiKeyHeader.set(exchange.getRequestHeaders().getFirst("X-Api-Key"));
            hitCount.incrementAndGet();
            byte[] body = "{\"ok\":true,\"echo\":\"pong\"}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(body);
            }
        });
        httpServer.createContext("/error", exchange -> {
            byte[] body = "server exploded".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(500, body.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(body);
            }
        });
        httpServer.start();

        llmStub = new RecordingLlmTestClient();

        engine = new WorkflowEngine(mapper,
                List.of(new StartExecutor(), new EndExecutor(),
                        new com.aip.platform.workflow.engine.executor.VariableExecutor(),
                        new LlmExecutor(llmStub, null, mapper),
                        new HttpExecutor(mapper),
                        new ScriptExecutor(scriptService, mapper),
                        new ToolExecutor(toolRegistry(), mapper)),
                session.getMapper(WfInstanceMapper.class),
                session.getMapper(WfNodeRunMapper.class),
                Runnable::run, new GraphSchedulerRegistry(), new WorkflowEventBus(),
                0L, 0, 1000L);
    }

    @AfterEach
    void tearDown() {
        if (httpServer != null) {
            httpServer.stop(0);
        }
    }

    /** 工具注册中心：BUILTIN 桩 provider（固定 schema + 回显执行） */
    private ToolRegistry toolRegistry() {
        ToolProvider builtin = new ToolProvider() {
            @Override
            public String toolType() {
                return ToolDefinition.TYPE_BUILTIN;
            }

            @Override
            public ToolHandle resolve(ToolDefinition tool) {
                return new ToolHandle() {
                    @Override
                    public String name() {
                        return "echo_tool";
                    }

                    @Override
                    public String description() {
                        return "回显工具";
                    }

                    @Override
                    public String jsonSchema() {
                        return "{\"type\":\"object\",\"required\":[\"text\"],"
                                + "\"properties\":{\"text\":{\"type\":\"string\"},\"times\":{\"type\":\"integer\"}}}";
                    }

                    @Override
                    public String originalRef() {
                        return "echo";
                    }

                    @Override
                    public String execute(String argsJson) {
                        Map<String, Object> args;
                        try {
                            args = new ObjectMapper().readValue(argsJson, Map.class);
                        } catch (Exception e) {
                            throw new BusinessException("参数解析失败");
                        }
                        String text = String.valueOf(args.get("text"));
                        int times = args.get("times") instanceof Number n ? n.intValue() : 1;
                        return "{\"echoed\":\"" + text.repeat(times) + "\"}";
                    }
                };
            }
        };
        return new ToolRegistry(
                session.getMapper(com.aip.platform.tools.mapper.ToolDefinitionMapper.class),
                List.of(builtin),
                new ObjectMapper());
    }

    private long insertTool(String toolCode, int status) {
        exec("INSERT INTO tool_definition (tool_code, tool_name, tool_type, description, input_schema, status, del_flag) VALUES ('"
                + toolCode + "', '回显', 'BUILTIN', 'echo', NULL, " + status + ", 0)");
        return count("SELECT MAX(tool_id) FROM tool_definition");
    }

    // ============================ 画布构造 ============================

    private GraphNode node(String id, String type, String name, Map<String, Object> data) {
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

    private WfDefinition insertDef(String code, GraphNode... nodes) throws Exception {
        GraphDef g = new GraphDef();
        g.setNodes(List.of(nodes));
        g.setEdges(List.of(edge("e1", nodes[0].getId(), nodes[1].getId()),
                edge("e2", nodes[1].getId(), nodes[2].getId())));
        WfDefinition def = new WfDefinition();
        def.setDefCode(code);
        def.setDefName(code);
        def.setGraphJson(mapper.writeValueAsString(g));
        def.setVersion(0);
        def.setStatus(WfDefinition.STATUS_DRAFT);
        def.setPublished(0);
        def.setDeptId(1L);
        session.getMapper(com.aip.platform.workflow.mapper.WfDefinitionMapper.class).insert(def);
        return def;
    }

    private GraphNode start(Map<String, Object> data) {
        return node("start_1", "start", "开始", data);
    }

    private GraphNode end(String template) {
        return node("end_1", "end", "结束", Map.of("outputTemplate", template));
    }

    // ============================ 4.4 Tool ============================

    @Test
    void toolCallSucceeds() throws Exception {
        long toolId = insertTool("echo_tool", 0);
        WfDefinition def = insertDef("WF_TOOL_OK",
                start(null),
                node("tool_1", "tool", "工具", Map.of(
                        "toolId", toolId,
                        "params", Map.of("text", "{{q}}", "times", 2))),
                end("{{tool_1.output.echoed}}"));

        WfInstance done = engine.run(def, Map.of("q", "hi"), WfInstance.TRIGGER_MANUAL);
        assertEquals(WfInstance.STATUS_SUCCESS, done.getStatus(), done.getErrorMsg());
        assertEquals("hihi", outputText(done));
    }

    @Test
    void toolInvalidArgumentsFail() throws Exception {
        long toolId = insertTool("echo_tool", 0);
        WfDefinition def = insertDef("WF_TOOL_BAD",
                start(null),
                node("tool_1", "tool", "工具", Map.of(
                        "toolId", toolId,
                        "params", Map.of("times", 2))),
                end("x"));

        WfInstance done = engine.run(def, Map.of(), WfInstance.TRIGGER_MANUAL);
        assertEquals(WfInstance.STATUS_FAILED, done.getStatus());
        assertTrue(done.getErrorMsg().contains("text"), done.getErrorMsg());
    }

    @Test
    void toolDisabledFails() throws Exception {
        long toolId = insertTool("echo_tool", 1);
        WfDefinition def = insertDef("WF_TOOL_OFF",
                start(null),
                node("tool_1", "tool", "工具", Map.of(
                        "toolId", toolId,
                        "params", Map.of("text", "x"))),
                end("x"));

        WfInstance done = engine.run(def, Map.of(), WfInstance.TRIGGER_MANUAL);
        assertEquals(WfInstance.STATUS_FAILED, done.getStatus());
        assertTrue(done.getErrorMsg().contains("停用"), done.getErrorMsg());
    }

    // ============================ 4.7 Script ============================

    @Test
    void scriptReturnsJsonOutput() throws Exception {
        when(scriptService.runInline(anyString(), anyString(), any(), isNull()))
                .thenReturn(ScriptResult.builder()
                        .success(true).exitCode(0).costMs(10)
                        .stdout("{\"result\":42}").stderr("").build());
        WfDefinition def = insertDef("WF_SCRIPT_JSON",
                start(null),
                node("script_1", "script", "脚本", Map.of(
                        "code", "print(json.dumps({'result': 42}))",
                        "params", Map.of("x", 1))),
                end("{{script_1.output.result}}"));

        WfInstance done = engine.run(def, Map.of(), WfInstance.TRIGGER_MANUAL);
        assertEquals(WfInstance.STATUS_SUCCESS, done.getStatus(), done.getErrorMsg());
        assertEquals("42", outputText(done));
    }

    @Test
    void scriptNonZeroExitFails() throws Exception {
        when(scriptService.runInline(anyString(), anyString(), any(), isNull()))
                .thenReturn(ScriptResult.builder()
                        .success(false).exitCode(1).costMs(5)
                        .stdout("").stderr("Traceback (most recent call last):\n  boom").build());
        WfDefinition def = insertDef("WF_SCRIPT_ERR",
                start(null),
                node("script_1", "script", "脚本", Map.of("code", "raise Exception('boom')")),
                end("x"));

        WfInstance done = engine.run(def, Map.of(), WfInstance.TRIGGER_MANUAL);
        assertEquals(WfInstance.STATUS_FAILED, done.getStatus());
        assertTrue(done.getErrorMsg().contains("boom"), done.getErrorMsg());
    }

    @Test
    void scriptTimeoutFails() throws Exception {
        when(scriptService.runInline(anyString(), anyString(), any(), isNull()))
                .thenReturn(ScriptResult.builder()
                        .success(false).exitCode(-1).costMs(30000).timedOut(true)
                        .stdout("").stderr("").build());
        WfDefinition def = insertDef("WF_SCRIPT_TO",
                start(null),
                node("script_1", "script", "脚本", Map.of(
                        "code", "import time; time.sleep(100)",
                        "timeoutSec", 1)),
                end("x"));

        WfInstance done = engine.run(def, Map.of(), WfInstance.TRIGGER_MANUAL);
        assertEquals(WfInstance.STATUS_FAILED, done.getStatus());
        assertTrue(done.getErrorMsg().contains("超时"), done.getErrorMsg());
    }

    // ============================ 4.9 LLM ============================

    @Test
    void llmStructuredOutputValidated() throws Exception {
        // 模型返回符合 Schema 的 JSON
        llmStub.response = LlmResponse.builder().success(true)
                .content("{\"city\":\"北京\",\"temp\":20}").totalTokens(10).build();
        WfDefinition def = insertDef("WF_LLM_JSON",
                start(null),
                node("llm_1", "llm", "模型", Map.of(
                        "userPrompt", "查询 {{city}} 天气",
                        "outputSchema", "{\"type\":\"object\",\"required\":[\"city\",\"temp\"],"
                                + "\"properties\":{\"city\":{\"type\":\"string\"},\"temp\":{\"type\":\"number\"}}}")),
                end("{{llm_1.output.temp}} 度"));

        WfInstance done = engine.run(def, Map.of("city", "北京"), WfInstance.TRIGGER_MANUAL);
        assertEquals(WfInstance.STATUS_SUCCESS, done.getStatus(), done.getErrorMsg());
        assertEquals("20 度", outputText(done));
    }

    @Test
    void llmStructuredOutputSchemaMismatchFails() throws Exception {
        llmStub.response = LlmResponse.builder().success(true)
                .content("{\"city\":\"北京\"}").totalTokens(10).build();
        WfDefinition def = insertDef("WF_LLM_MISMATCH",
                start(null),
                node("llm_1", "llm", "模型", Map.of(
                        "userPrompt", "查询天气",
                        "outputSchema", "{\"type\":\"object\",\"required\":[\"city\",\"temp\"],"
                                + "\"properties\":{\"city\":{\"type\":\"string\"},\"temp\":{\"type\":\"number\"}}}")),
                end("x"));

        WfInstance done = engine.run(def, Map.of(), WfInstance.TRIGGER_MANUAL);
        assertEquals(WfInstance.STATUS_FAILED, done.getStatus());
        assertTrue(done.getErrorMsg().contains("temp"), done.getErrorMsg());
    }

    @Test
    void llmImagesOnNonVisionModelRejected() throws Exception {
        WfDefinition def = insertDef("WF_LLM_IMG",
                start(null),
                node("llm_1", "llm", "模型", Map.of(
                        "userPrompt", "描述图片",
                        "images", List.of("https://example.com/a.png"))),
                end("x"));

        WfInstance done = engine.run(def, Map.of(), WfInstance.TRIGGER_MANUAL);
        assertEquals(WfInstance.STATUS_FAILED, done.getStatus());
        assertTrue(done.getErrorMsg().contains("图片"), done.getErrorMsg());
    }

    // ============================ 4.10 HTTP ============================

    @Test
    void httpBearerAuthSent() throws Exception {
        String url = "http://127.0.0.1:" + port() + "/api";
        WfDefinition def = insertDef("WF_HTTP_BEARER",
                start(null),
                node("http_1", "http", "HTTP", Map.of(
                        "url", url,
                        "authType", "bearer",
                        "authToken", "my-token")),
                end("{{http_1.output.ok}}"));

        WfInstance done = engine.run(def, Map.of(), WfInstance.TRIGGER_MANUAL);
        assertEquals(WfInstance.STATUS_SUCCESS, done.getStatus(), done.getErrorMsg());
        assertEquals("Bearer my-token", lastAuthorization.get());
        assertEquals("true", outputText(done));
    }

    @Test
    void httpApiKeyCustomHeader() throws Exception {
        String url = "http://127.0.0.1:" + port() + "/api";
        WfDefinition def = insertDef("WF_HTTP_KEY",
                start(null),
                node("http_1", "http", "HTTP", Map.of(
                        "url", url,
                        "authType", "apiKey",
                        "authToken", "my-key",
                        "apiKeyHeader", "X-Api-Key")),
                end("{{http_1.output.echo}}"));

        WfInstance done = engine.run(def, Map.of(), WfInstance.TRIGGER_MANUAL);
        assertEquals(WfInstance.STATUS_SUCCESS, done.getStatus(), done.getErrorMsg());
        assertEquals("my-key", lastApiKeyHeader.get());
        assertEquals("pong", outputText(done));
    }

    @Test
    void httpNon2xxFails() throws Exception {
        String url = "http://127.0.0.1:" + port() + "/error";
        WfDefinition def = insertDef("WF_HTTP_ERR",
                start(null),
                node("http_1", "http", "HTTP", Map.of("url", url)),
                end("x"));

        WfInstance done = engine.run(def, Map.of(), WfInstance.TRIGGER_MANUAL);
        assertEquals(WfInstance.STATUS_FAILED, done.getStatus());
        assertTrue(done.getErrorMsg().contains("500"), done.getErrorMsg());
        assertTrue(done.getErrorMsg().contains("server exploded"), done.getErrorMsg());
    }

    // ============================ 4.11 Start ============================

    @Test
    void startRequiredInputMissingRejected() throws Exception {
        WfDefinition def = insertDef("WF_START_REQ",
                node("start_1", "start", "开始", Map.of(
                        "inputs", List.of(Map.of("name", "text", "type", "string", "required", true)))),
                node("noop", "variable", "占位", Map.of(
                        "operation", "assign", "value", "v")),
                end("{{text}}"));

        WfInstance done = engine.run(def, Map.of(), WfInstance.TRIGGER_MANUAL);
        assertEquals(WfInstance.STATUS_FAILED, done.getStatus());
        assertTrue(done.getErrorMsg().contains("text"), done.getErrorMsg());
    }

    @Test
    void startDefaultValueApplied() throws Exception {
        WfDefinition def = insertDef("WF_START_DEF",
                node("start_1", "start", "开始", Map.of(
                        "inputs", List.of(Map.of(
                                "name", "lang", "type", "string",
                                "required", false, "defaultValue", "zh")))),
                node("noop", "variable", "占位", Map.of(
                        "operation", "assign", "value", "v")),
                end("{{lang}}"));

        WfInstance done = engine.run(def, Map.of(), WfInstance.TRIGGER_MANUAL);
        assertEquals(WfInstance.STATUS_SUCCESS, done.getStatus(), done.getErrorMsg());
        assertEquals("zh", outputText(done));
    }

    // ============================ 4.8 Agent 节点 ============================

    @Test
    void agentNodeInvokesPublishedAgent() throws Exception {
        // 种子：智能体 + v1 发布快照（systemPrompt 来自快照）
        exec("INSERT INTO agent_definition (agent_id, agent_code, agent_name, model_id, system_prompt, mode, status, published_version, dept_id) VALUES "
                + "(1, 'AG_WF', '工作流智能体', 1, '草稿提示词', 'chat', 0, 1, 1)");
        exec("INSERT INTO agent_definition_version (agent_id, version, config_json, create_time) VALUES "
                + "(1, 1, '{\"modelId\":1,\"systemPrompt\":\"快照提示词\",\"mode\":\"chat\"}', NOW())");

        llmStub.response = LlmResponse.builder().success(true)
                .content("智能体回复：已处理").totalTokens(12).build();

        // 引擎换带 AgentExecutor 的执行器集
        WorkflowEngine agentEngine = new WorkflowEngine(mapper,
                List.of(new StartExecutor(), new EndExecutor(),
                        new com.aip.platform.workflow.engine.executor.AgentExecutor(
                                new SnapshotResolver(
                                        session.getMapper(com.aip.platform.workflow.mapper.WfDefinitionMapper.class),
                                        session.getMapper(com.aip.platform.workflow.mapper.WfDefinitionVersionMapper.class),
                                        session.getMapper(com.aip.platform.agent.mapper.AgentDefinitionMapper.class),
                                        session.getMapper(com.aip.platform.agent.mapper.AgentDefinitionVersionMapper.class),
                                        mapper),
                                llmStub,
                                null, null)),
                session.getMapper(WfInstanceMapper.class),
                session.getMapper(WfNodeRunMapper.class),
                Runnable::run, new GraphSchedulerRegistry(), new WorkflowEventBus(),
                0L, 0, 1000L);

        WfDefinition def = insertDef("WF_AGENT_OK",
                start(null),
                node("agent_1", "agent", "智能体", Map.of(
                        "agentId", 1L,
                        "input", "处理订单 {{orderId}}")),
                end("{{agent_1.output}}"));

        WfInstance done = agentEngine.run(def, Map.of("orderId", "1001"), WfInstance.TRIGGER_MANUAL);
        assertEquals(WfInstance.STATUS_SUCCESS, done.getStatus(), done.getErrorMsg());
        assertEquals("智能体回复：已处理", outputText(done));
        // 快照提示词生效（不是草稿提示词）
        List<LlmMessage> messages = llmStub.lastMessages;
        assertEquals("快照提示词", messages.get(0).getContent());
        assertEquals("处理订单 1001", messages.get(messages.size() - 1).getContent());
    }

    @Test
    void agentNodeWithoutAgentIdFails() throws Exception {
        WorkflowEngine agentEngine = new WorkflowEngine(mapper,
                List.of(new StartExecutor(), new EndExecutor(),
                        new com.aip.platform.workflow.engine.executor.AgentExecutor(
                                new SnapshotResolver(
                                        session.getMapper(com.aip.platform.workflow.mapper.WfDefinitionMapper.class),
                                        session.getMapper(com.aip.platform.workflow.mapper.WfDefinitionVersionMapper.class),
                                        session.getMapper(com.aip.platform.agent.mapper.AgentDefinitionMapper.class),
                                        session.getMapper(com.aip.platform.agent.mapper.AgentDefinitionVersionMapper.class),
                                        mapper),
                                llmStub, null, null)),
                session.getMapper(WfInstanceMapper.class),
                session.getMapper(WfNodeRunMapper.class),
                Runnable::run, new GraphSchedulerRegistry(), new WorkflowEventBus(),
                0L, 0, 1000L);

        WfDefinition def = insertDef("WF_AGENT_NOID",
                start(null),
                node("agent_1", "agent", "智能体", Map.of("input", "hi")),
                end("x"));

        WfInstance done = agentEngine.run(def, Map.of(), WfInstance.TRIGGER_MANUAL);
        assertEquals(WfInstance.STATUS_FAILED, done.getStatus());
        assertTrue(done.getErrorMsg().contains("agentId") || done.getErrorMsg().contains("智能体"),
                done.getErrorMsg());
    }

    // ============================ 工具方法 ============================

    private int port() {
        return httpServer.getAddress().getPort();
    }

    /** output_data JSON 字符串字面量解包 */
    private String outputText(WfInstance instance) {
        String raw = instance.getOutputData();
        if (raw == null) {
            return null;
        }
        try {
            Object parsed = mapper.readValue(raw, Object.class);
            if (parsed instanceof String s) {
                return s;
            }
            return raw;
        } catch (Exception ignored) {
            return raw;
        }
    }
}
