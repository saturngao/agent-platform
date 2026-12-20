package com.aip.platform.llm.client;

import com.aip.platform.llm.entity.LlmModel;
import com.aip.platform.llm.service.ILlmCallLogService;
import com.aip.platform.llm.service.ILlmModelService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 任务组 5 验收（tool-calling / LlmClient tools）：
 * 5.1 LlmMessage 序列化（多模态 content 数组、assistant.tool_calls 回灌、tool 消息 tool_call_id）
 * 5.2 chat 带 tools：请求体 tools 数组；响应 tool_calls 解析（多调用顺序与 id 保留）+ finish_reason
 * 5.3 stream 带 tools：分片 arguments 累积（ToolCallAccumulator），流结束输出完整 JSON
 */
class LlmClientToolsTest {

    private final ObjectMapper mapper = new ObjectMapper();

    private LlmClient client;
    private HttpServer server;
    private final AtomicReference<String> lastRequestBody = new AtomicReference<>();

    @BeforeEach
    void setUp() throws Exception {
        // HTTP 桩：/chat/completions 返回 lastResponse（默认普通文本）
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/chat/completions", exchange -> {
            lastRequestBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] body = lastResponse.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(body);
            }
        });
        server.start();

        client = new LlmClient(mapper,
                Mockito.mock(ILlmModelService.class),
                Mockito.mock(ILlmCallLogService.class));
    }

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop(0);
        }
    }

    /** 下次请求的响应体（默认普通文本） */
    private volatile String lastResponse =
            "{\"model\":\"stub\",\"choices\":[{\"finish_reason\":\"stop\",\"message\":{\"role\":\"assistant\",\"content\":\"你好\"}}],"
                    + "\"usage\":{\"prompt_tokens\":5,\"completion_tokens\":3,\"total_tokens\":8}}";

    private LlmModel model() {
        LlmModel model = new LlmModel();
        model.setModelId(1L);
        model.setModelName("桩模型");
        model.setModelCode("stub");
        model.setEndpoint("http://127.0.0.1:" + server.getAddress().getPort());
        model.setApiKey("test-key");
        model.setStatus(0);
        model.setSupportJson(0);
        return model;
    }

    // ============================ 5.2 非流式 tool_calls 解析 ============================

    @Test
    void chatParsesToolCallsWithOrderAndIdsPreserved() {
        lastResponse = "{\"model\":\"stub\",\"choices\":[{\"finish_reason\":\"tool_calls\",\"message\":{"
                + "\"role\":\"assistant\",\"content\":\"\","
                + "\"tool_calls\":["
                + "{\"id\":\"call_1\",\"type\":\"function\",\"function\":{\"name\":\"echo\",\"arguments\":\"{\\\"text\\\":\\\"hi\\\"}\"}},"
                + "{\"id\":\"call_2\",\"type\":\"function\",\"function\":{\"name\":\"search\",\"arguments\":\"{\\\"q\\\":\\\"周报\\\"}\"}}"
                + "]}}],"
                + "\"usage\":{\"prompt_tokens\":10,\"completion_tokens\":5,\"total_tokens\":15}}";

        LlmResponse resp = client.chat(model(),
                List.of(LlmMessage.user("帮我处理")), List.of(echoTool()), null, null, "test", null);
        assertTrue(resp.isSuccess());
        assertTrue(resp.hasToolCalls());
        assertEquals("tool_calls", resp.getFinishReason());
        List<LlmToolCall> calls = resp.getToolCalls();
        assertEquals(2, calls.size());
        // 顺序与 id 保留
        assertEquals("call_1", calls.get(0).getId());
        assertEquals("echo", calls.get(0).getName());
        assertEquals("{\"text\":\"hi\"}", calls.get(0).getArguments());
        assertEquals("call_2", calls.get(1).getId());
        assertEquals("search", calls.get(1).getName());
        assertEquals(15, resp.getTotalTokens());
    }

    @Test
    void chatWithoutToolCallsKeepsTextOnly() {
        LlmResponse resp = client.chat(model(),
                List.of(LlmMessage.user("hi")), null, null, "test", null);
        assertTrue(resp.isSuccess());
        assertFalse(resp.hasToolCalls());
        assertNull(resp.getToolCalls());
        assertEquals("stop", resp.getFinishReason());
        assertEquals("你好", resp.getContent());
    }

    @Test
    void chatSendsToolsInRequestBody() throws Exception {
        client.chat(model(), List.of(LlmMessage.user("hi")),
                List.of(echoTool()), null, null, "test", null);

        JsonNode body = mapper.readTree(lastRequestBody.get());
        assertTrue(body.has("tools"), "请求体应含 tools 数组");
        JsonNode tools = body.get("tools");
        assertEquals(1, tools.size());
        JsonNode fn = tools.get(0).path("function");
        assertEquals("function", tools.get(0).path("type").asText());
        assertEquals("echo", fn.path("name").asText());
        assertEquals("回显", fn.path("description").asText());
        assertEquals("string", fn.path("parameters").path("properties").path("text").path("type").asText());
    }

    @Test
    void chatWithoutToolsOmitsToolsField() throws Exception {
        client.chat(model(), List.of(LlmMessage.user("hi")), null, null, "test", null);
        assertFalse(mapper.readTree(lastRequestBody.get()).has("tools"));
    }

    // ============================ 5.1 消息序列化 ============================

    @Test
    void assistantToolCallsAndToolMessageSerializedToWire() throws Exception {
        List<LlmMessage> messages = List.of(
                LlmMessage.system("你是助手"),
                LlmMessage.user("查一下"),
                LlmMessage.assistantToolCalls(List.of(LlmToolCall.of("call_9", "echo", "{\"text\":\"hi\"}"))),
                LlmMessage.tool("call_9", "{\"echoed\":\"hi\"}"));

        client.chat(model(), messages, List.of(echoTool()), null, null, "test", null);

        JsonNode body = mapper.readTree(lastRequestBody.get());
        JsonNode arr = body.path("messages");
        assertEquals(4, arr.size());
        // assistant.tool_calls 回灌协议
        JsonNode assistant = arr.get(2);
        assertEquals("assistant", assistant.path("role").asText());
        JsonNode calls = assistant.path("tool_calls");
        assertTrue(calls.isArray() && calls.size() == 1);
        assertEquals("call_9", calls.get(0).path("id").asText());
        assertEquals("function", calls.get(0).path("type").asText());
        assertEquals("echo", calls.get(0).path("function").path("name").asText());
        assertEquals("{\"text\":\"hi\"}", calls.get(0).path("function").path("arguments").asText());
        // tool 消息：role + tool_call_id + content
        JsonNode toolMsg = arr.get(3);
        assertEquals("tool", toolMsg.path("role").asText());
        assertEquals("call_9", toolMsg.path("tool_call_id").asText());
        assertEquals("{\"echoed\":\"hi\"}", toolMsg.path("content").asText());
    }

    @Test
    void multimodalUserMessageSerializedAsContentArray() throws Exception {
        List<LlmMessage> messages = List.of(
                LlmMessage.userMultimodal("描述这张图", List.of("https://example.com/a.png")));

        client.chat(model(), messages, null, null, "test", null);

        JsonNode content = mapper.readTree(lastRequestBody.get())
                .path("messages").get(0).path("content");
        assertTrue(content.isArray(), "多模态 content 应为数组");
        assertEquals(2, content.size());
        assertEquals("text", content.get(0).path("type").asText());
        assertEquals("描述这张图", content.get(0).path("text").asText());
        assertEquals("image_url", content.get(1).path("type").asText());
        assertEquals("https://example.com/a.png", content.get(1).path("image_url").path("url").asText());
    }

    @Test
    void plainUserMessageKeepsStringContent() throws Exception {
        client.chat(model(), List.of(LlmMessage.user("hi")), null, null, "test", null);
        JsonNode content = mapper.readTree(lastRequestBody.get())
                .path("messages").get(0).path("content");
        assertTrue(content.isTextual());
        assertEquals("hi", content.asText());
    }

    // ============================ 5.3 流式分片累积 ============================

    @Test
    void streamAccumulatesFragmentedToolCallArguments() throws Exception {
        // SSE 桩：分片下发 tool_calls（首片 id+name，后续片 arguments 增量；共三片拼成完整 JSON）
        String sse = "data: {\"choices\":[{\"delta\":{\"role\":\"assistant\",\"tool_calls\":"
                + "[{\"index\":0,\"id\":\"call_1\",\"type\":\"function\",\"function\":{\"name\":\"echo\",\"arguments\":\"{\\\"text\\\":\"}}]}}]}\n\n"
                + "data: {\"choices\":[{\"delta\":{\"tool_calls\":"
                + "[{\"index\":0,\"function\":{\"arguments\":\"\\\"你好\\\"\"}}]}}]}\n\n"
                + "data: {\"choices\":[{\"delta\":{\"tool_calls\":"
                + "[{\"index\":0,\"function\":{\"arguments\":\"}\"}}]}}]}\n\n"
                + "data: {\"choices\":[{\"delta\":{},\"finish_reason\":\"tool_calls\"}]}\n\n"
                + "data: [DONE]\n\n";
        stubSseResponse(sse);

        List<String> chunks = client.stream(model(),
                List.of(LlmMessage.user("hi")), List.of(echoTool()), null, null, "test", null)
                .collectList().block();

        // 无文本 delta，只有最终的 TOOL_CALLS 标记 chunk
        assertEquals(1, chunks.size());
        String payload = chunks.get(0);
        assertTrue(payload.startsWith(LlmClient.TOOL_CALLS_MARKER), payload);
        String json = payload.substring(LlmClient.TOOL_CALLS_MARKER.length());
        List<LlmToolCall> calls = mapper.readValue(json,
                mapper.getTypeFactory().constructCollectionType(List.class, LlmToolCall.class));
        assertEquals(1, calls.size());
        assertEquals("call_1", calls.get(0).getId());
        assertEquals("echo", calls.get(0).getName());
        // 分片累积后 arguments 是完整合法 JSON
        assertEquals("{\"text\":\"你好\"}", calls.get(0).getArguments());
        assertTrue(mapper.readTree(calls.get(0).getArguments()).isObject());
    }

    @Test
    void streamWithoutToolsKeepsTextDeltas() {
        String sse = "data: {\"choices\":[{\"delta\":{\"content\":\"你\"}}]}\n\n"
                + "data: {\"choices\":[{\"delta\":{\"content\":\"好\"}}]}\n\n"
                + "data: [DONE]\n\n";
        stubSseResponse(sse);

        List<String> chunks = client.stream(model(),
                List.of(LlmMessage.user("hi")), null, null, "test", null)
                .collectList().block();
        assertEquals(List.of("你", "好"), chunks);
    }

    // ============================ 工具方法 ============================

    private ToolSpec echoTool() {
        return ToolSpec.of("echo", "回显",
                "{\"type\":\"object\",\"required\":[\"text\"],"
                        + "\"properties\":{\"text\":{\"type\":\"string\"}}}");
    }

    /** 把桩服务的响应切到 SSE 流模式（Content-Type: text/event-stream + 多行 data） */
    private void stubSseResponse(String sseBody) {
        server.removeContext("/chat/completions");
        server.createContext("/chat/completions", exchange -> {
            lastRequestBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] body = sseBody.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "text/event-stream");
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(body);
            }
        });
    }

    /** 占位避免未使用告警（Mockito mock 的 modelService 未直接断言） */
    @SuppressWarnings("unused")
    private Map<String, Object> unused() {
        return Map.of();
    }
}
