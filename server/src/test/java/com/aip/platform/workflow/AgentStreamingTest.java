package com.aip.platform.workflow;

import com.aip.platform.agent.entity.AgentConversation;
import com.aip.platform.agent.entity.AgentDefinition;
import com.aip.platform.agent.runtime.AgentSnapshot;
import com.aip.platform.agent.runtime.AgentStreamEvents;
import com.aip.platform.agent.runtime.ChatModeRunner;
import com.aip.platform.agent.runtime.ConversationState;
import com.aip.platform.agent.runtime.NativeToolCallStrategy;
import com.aip.platform.agent.runtime.AgentRuntime;
import com.aip.platform.agent.runtime.PromptToolCallStrategy;
import com.aip.platform.agent.runtime.StreamEventListener;
import com.aip.platform.llm.client.LlmClient;
import com.aip.platform.llm.client.LlmMessage;
import com.aip.platform.llm.client.LlmToolCall;
import com.aip.platform.llm.client.ToolSpec;
import com.aip.platform.llm.entity.LlmModel;
import com.aip.platform.tools.core.ToolHandle;
import com.aip.platform.tools.core.ToolRegistry;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 任务 7.7 验收（orchestration spec: Streaming reply）：
 * - 流式含工具调用：先 tool_start/tool_end 事件，再 text_delta 增量，最后 done
 * - 降级链路（非流式模型）：答案分片重放，事件契约一致
 * - 出错：error 事件 + 仍以 done 收口（连接正常关闭）
 * - 消息持久化与非流式链路一致（tool_calls_json 落库）
 */
class AgentStreamingTest extends LowcodeH2Base {

    private final ObjectMapper mapper = new ObjectMapper();

    private LlmModel model;

    @BeforeEach
    void initStream() {
        model = new LlmModel();
        model.setModelId(1L);
        model.setModelName("stream-model");
        model.setSupportTool(1);
        model.setSupportStream(1);
    }

    // ============================ 事件编码 ============================

    @Test
    void eventEncoding() {
        AgentStreamEvents events = new AgentStreamEvents(mapper);
        // tool_start
        String start = events.toolStart("echo", "{\"text\":\"x\"}");
        assertTrue(start.contains("\"type\":\"tool_start\""), start);
        assertTrue(start.contains("\"tool\":\"echo\""), start);
        // tool_end（成功）
        com.aip.platform.agent.runtime.AgentToolResult ok =
                new com.aip.platform.agent.runtime.AgentToolResult("c1", "echo");
        ok.setSuccess(true);
        ok.setResultJson("{\"echoed\":\"x\"}");
        ok.setCostMs(12);
        String end = events.toolEnd("echo", ok);
        assertTrue(end.contains("\"type\":\"tool_end\""), end);
        assertTrue(end.contains("\"success\":true"), end);
        assertTrue(end.contains("\"costMs\":12"), end);
        // tool_end（失败）
        com.aip.platform.agent.runtime.AgentToolResult fail =
                new com.aip.platform.agent.runtime.AgentToolResult("c2", "echo");
        fail.setSuccess(false);
        fail.setErrorMsg("下游超时");
        String endFail = events.toolEnd("echo", fail);
        assertTrue(endFail.contains("\"success\":false"), endFail);
        assertTrue(endFail.contains("下游超时"), endFail);
        // text_delta / done / error
        assertTrue(events.textDelta("片段").contains("\"type\":\"text_delta\""));
        String done = events.done(123L, "完整答案", 456);
        assertTrue(done.contains("\"type\":\"done\""), done);
        assertTrue(done.contains("\"messageId\":123"), done);
        assertTrue(events.error("原因").contains("\"type\":\"error\""));
    }

    // ============================ runStream：native 流式含工具 ============================

    /** 流式脚本桩：覆写 stream 7 参重载按脚本回放（工具阶段发 TOOL_CALLS 标记） */
    static class ScriptedStreamLlmClient extends LlmClient {
        final List<List<String>> rounds;
        final List<List<LlmMessage>> sentMessages = new ArrayList<>();
        final List<List<ToolSpec>> sentTools = new ArrayList<>();
        int index = 0;

        ScriptedStreamLlmClient(List<List<String>> rounds) {
            super(new ObjectMapper(), null, null);
            this.rounds = rounds;
        }

        @Override
        public Flux<String> stream(LlmModel model, List<LlmMessage> messages, List<ToolSpec> tools,
                                   Double temperature, Integer maxTokens, String bizType, String bizId) {
            sentMessages.add(new ArrayList<>(messages));
            sentTools.add(tools);
            List<String> chunks = rounds.get(Math.min(index++, rounds.size() - 1));
            return Flux.fromIterable(chunks);
        }
    }

    private List<String> streamRounds() {
        return null;
    }

    @Test
    void runStreamNativeToolThenAnswer() {
        // 脚本：第 1 轮发 TOOL_CALLS 标记（工具阶段）→ 第 2 轮发文本增量（最终答案）
        List<List<String>> rounds = List.of(
                List.of(LlmClient.TOOL_CALLS_MARKER
                        + "[{\"id\":\"c1\",\"name\":\"echo\",\"arguments\":\"{\\\"text\\\":\\\"周报\\\"}\"}]"),
                List.of("查询", "完成"));
        ScriptedStreamLlmClient client = new ScriptedStreamLlmClient(rounds);
        AgentRuntime runtime = new AgentRuntime(client, mapper, 3);
        AgentSnapshot snap = new AgentSnapshot();
        snap.setAgentId(7L);
        snap.setSystemPrompt("你是测试助手");
        NativeToolCallStrategy strategy = new NativeToolCallStrategy(client);

        List<String> events = new CopyOnWriteArrayList<>();
        StreamEventListener listener = new StreamEventListener(new AgentStreamEvents(mapper));
        com.aip.platform.agent.runtime.AgentRunResult result =
                runtime.runStream(snap, model, baseMessages(),
                        List.of(echoTool()), strategy, listener);
        drain(listener, events);

        assertTrue(result.isSuccess(), String.valueOf(result.getErrorMsg()));
        assertEquals("查询完成", result.getAnswer());
        assertEquals(1, result.getToolRecords().size());
        // 事件顺序：tool_start → tool_end → text_delta ×2
        assertEquals(4, events.size(), String.valueOf(events));
        assertTrue(events.get(0).contains("\"type\":\"tool_start\""), events.get(0));
        assertTrue(events.get(1).contains("\"type\":\"tool_end\""), events.get(1));
        assertTrue(events.get(1).contains("\"success\":true"), events.get(1));
        assertTrue(events.get(2).contains("\"type\":\"text_delta\""), events.get(2));
        assertTrue(events.get(2).contains("查询"), events.get(2));
        assertTrue(events.get(3).contains("完成"), events.get(3));
        // 工具阶段不推文本：text_delta 只来自第 2 轮
        long deltas = events.stream().filter(e -> e.contains("text_delta")).count();
        assertEquals(2, deltas);
    }

    @Test
    void runStreamToolResultFedBackSecondRound() {
        // 工具执行后回灌：第 2 轮消息含 assistant(tool_calls) + tool 结果
        List<List<String>> rounds = List.of(
                List.of(LlmClient.TOOL_CALLS_MARKER
                        + "[{\"id\":\"c1\",\"name\":\"echo\",\"arguments\":\"{\\\"text\\\":\\\"数据\\\"}\"}]"),
                List.of("好的"));
        ScriptedStreamLlmClient client = new ScriptedStreamLlmClient(rounds);
        AgentRuntime runtime = new AgentRuntime(client, mapper, 3);
        AgentSnapshot snap = new AgentSnapshot();
        snap.setAgentId(7L);
        snap.setSystemPrompt("你是测试助手");

        StreamEventListener listener = new StreamEventListener(new AgentStreamEvents(mapper));
        runtime.runStream(snap, model, baseMessages(), List.of(echoTool()),
                new NativeToolCallStrategy(client), listener);

        assertEquals(2, client.sentMessages.size());
        List<LlmMessage> second = client.sentMessages.get(1);
        LlmMessage intent = second.get(second.size() - 2);
        assertEquals(LlmMessage.ROLE_ASSISTANT, intent.getRole());
        assertEquals("c1", intent.getToolCalls().get(0).getId());
        LlmMessage feedback = second.get(second.size() - 1);
        assertEquals(LlmMessage.ROLE_TOOL, feedback.getRole());
        assertTrue(String.valueOf(feedback.getContent()).contains("数据"));
    }

    @Test
    void runStreamErrorEmitsErrorEvents() {
        // 模型流失败（sink.error 传播为 RuntimeException）→ runStream 失败 + error 事件
        ScriptedStreamLlmClient failing = new ScriptedStreamLlmClient(List.of()) {
            @Override
            public Flux<String> stream(LlmModel model, List<LlmMessage> messages, List<ToolSpec> tools,
                                       Double temperature, Integer maxTokens, String bizType, String bizId) {
                return Flux.error(new RuntimeException("网关 502"));
            }
        };
        AgentRuntime runtime = new AgentRuntime(failing, mapper, 3);
        AgentSnapshot snap = new AgentSnapshot();
        snap.setAgentId(7L);
        snap.setSystemPrompt("你是测试助手");

        StreamEventListener listener = new StreamEventListener(new AgentStreamEvents(mapper));
        com.aip.platform.agent.runtime.AgentRunResult result =
                runtime.runStream(snap, model, baseMessages(), List.of(),
                        new NativeToolCallStrategy(failing), listener);
        List<String> events = new CopyOnWriteArrayList<>();
        drain(listener, events);

        assertFalse(result.isSuccess());
        // 错误事件已推（AgentRuntime catch 回调 onError）
        assertTrue(events.stream().anyMatch(e -> e.contains("\"type\":\"error\"")),
                String.valueOf(events));
        assertTrue(events.get(0).contains("网关 502"), events.get(0));
    }

    @Test
    void runStreamFallbackReplaysAnswerAsDeltas() {
        // 降级策略（support_tool=0）：非流式循环，答案分片重放（行为一致）
        LlmModel fallbackModel = new LlmModel();
        fallbackModel.setModelName("fallback-model");
        fallbackModel.setSupportTool(0);
        ScriptedNonStreamLlmClient client = new ScriptedNonStreamLlmClient(List.of(
                com.aip.platform.llm.client.LlmResponse.builder().success(true).content(
                        "```tool\n{\"tool\":\"echo\",\"args\":{\"text\":\"降级\"}}\n```").build(),
                com.aip.platform.llm.client.LlmResponse.builder().success(true).content(
                        "降级链路最终答案").build()));
        AgentRuntime runtime = new AgentRuntime(client, mapper, 3);
        AgentSnapshot snap = new AgentSnapshot();
        snap.setAgentId(7L);
        snap.setSystemPrompt("你是测试助手");
        PromptToolCallStrategy strategy = new PromptToolCallStrategy(client, mapper);

        StreamEventListener listener = new StreamEventListener(new AgentStreamEvents(mapper));
        com.aip.platform.agent.runtime.AgentRunResult result =
                runtime.runStream(snap, fallbackModel, baseMessages(),
                        List.of(echoTool()), strategy, listener);
        List<String> events = new CopyOnWriteArrayList<>();
        drain(listener, events);

        assertTrue(result.isSuccess(), String.valueOf(result.getErrorMsg()));
        assertEquals("降级链路最终答案", result.getAnswer());
        // 事件顺序：工具 start/end 在前，text_delta 重放在后
        assertTrue(events.get(0).contains("tool_start"), events.get(0));
        assertTrue(events.get(1).contains("tool_end"), events.get(1));
        // 答案分片重放（24 字符一片）
        String joined = String.join("",
                events.stream().filter(e -> e.contains("text_delta"))
                        .map(e -> e.replaceAll(".*\"text\":\"", "").replaceAll("\"}.*", ""))
                        .toList());
        assertEquals("降级链路最终答案", joined);
    }

    // ============================ ChatModeRunner.runStream 持久化 ============================

    @Test
    void chatRunnerStreamPersistsToolRecords() {
        // 与 AgentModeRunnersTest 同套路：runStream 落库 tool_calls_json + done 语义
        com.aip.platform.agent.mapper.AgentMessageMapper msgMapper =
                session.getMapper(com.aip.platform.agent.mapper.AgentMessageMapper.class);
        com.aip.platform.agent.mapper.AgentConversationMapper convMapper =
                session.getMapper(com.aip.platform.agent.mapper.AgentConversationMapper.class);

        List<List<String>> rounds = List.of(
                List.of(LlmClient.TOOL_CALLS_MARKER
                        + "[{\"id\":\"c1\",\"name\":\"st_echo\",\"arguments\":\"{\\\"text\\\":\\\"流\\\"}\"}]"),
                List.of("流式回答"));
        ScriptedStreamLlmClient client = new ScriptedStreamLlmClient(rounds);
        AgentRuntime runtime = new AgentRuntime(client, mapper, 3);
        // 匿名 ToolRegistry 子类覆写 resolveForAgent 返回固定工具（避免真实 HTTP 调用）
        ToolRegistry fixedRegistry = new ToolRegistry(
                session.getMapper(com.aip.platform.tools.mapper.ToolDefinitionMapper.class),
                List.of(), mapper) {
            @Override
            public List<ToolHandle> resolveForAgent(String toolsJson, Long agentId) {
                return List.of(echoTool("st_echo"));
            }
        };
        ChatModeRunner runner = new ChatModeRunner(msgMapper, convMapper, fixedRegistry,
                client, mapper, null, null, runtime,
                new NativeToolCallStrategy(client), new PromptToolCallStrategy(client, mapper));

        AgentConversation conv = new AgentConversation();
        conv.setAgentId(7L);
        conv.setUserId(1L);
        conv.setTitle("流式会话");
        conv.setMessageCount(0);
        conv.setStatus(AgentConversation.STATUS_NORMAL);
        conv.setCreateTime(LocalDateTime.now());
        conv.setUpdateTime(LocalDateTime.now());
        convMapper.insert(conv);

        AgentSnapshot snap = new AgentSnapshot();
        snap.setAgentId(7L);
        snap.setSystemPrompt("你是流式助手");
        StreamEventListener listener = new StreamEventListener(new AgentStreamEvents(mapper));

        com.aip.platform.agent.dto.AgentReplyDTO dto = runner.runStream(snap, model, conv,
                "你好", new ConversationState(mapper), listener);

        assertTrue(dto.getSuccess(), String.valueOf(dto.getErrorMsg()));
        assertEquals("流式回答", dto.getContent());
        // 工具记录已落库（spec: Message records show tool calls）
        com.aip.platform.agent.entity.AgentMessage reply = msgMapper.selectById(dto.getMessageId());
        assertNotNull(reply.getToolCallsJson());
        assertTrue(reply.getToolCallsJson().contains("st_echo"), reply.getToolCallsJson());
        assertEquals(2, count("SELECT message_count FROM agent_conversation WHERE conv_id="
                + conv.getConvId()));
    }

    // ============================ 桩与工具 ============================

    /** 非流式脚本桩（降级链路） */
    static class ScriptedNonStreamLlmClient extends LlmClient {
        final List<com.aip.platform.llm.client.LlmResponse> script;
        int index = 0;

        ScriptedNonStreamLlmClient(List<com.aip.platform.llm.client.LlmResponse> script) {
            super(new ObjectMapper(), null, null);
            this.script = script;
        }

        @Override
        public com.aip.platform.llm.client.LlmResponse chat(LlmModel model, List<LlmMessage> messages,
                                                            List<ToolSpec> tools, Double temperature,
                                                            Integer maxTokens, String bizType, String bizId) {
            return script.get(Math.min(index++, script.size() - 1));
        }
    }

    private void drain(StreamEventListener listener, List<String> out) {
        String event;
        while ((event = listener.poll()) != null) {
            out.add(event);
        }
    }

    private List<LlmMessage> baseMessages() {
        List<LlmMessage> messages = new ArrayList<>();
        messages.add(LlmMessage.system("你是测试助手"));
        messages.add(LlmMessage.user("帮我查周报"));
        return messages;
    }

    private ToolHandle echoTool() {
        return echoTool("echo");
    }

    private ToolHandle echoTool(String name) {
        return new ToolHandle() {
            @Override
            public String name() {
                return name;
            }

            @Override
            public String description() {
                return "回显文本";
            }

            @Override
            public String jsonSchema() {
                return "{\"type\":\"object\",\"required\":[\"text\"],\"properties\":{\"text\":{\"type\":\"string\"}}}";
            }

            @Override
            public String originalRef() {
                return name;
            }

            @Override
            public String execute(String argsJson) {
                try {
                    var args = mapper.readTree(argsJson);
                    return "{\"echoed\":\"" + args.path("text").asText("") + "\"}";
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            }
        };
    }
}
