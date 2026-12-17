package com.aip.platform.workflow;

import com.aip.platform.agent.entity.AgentDefinition;
import com.aip.platform.agent.runtime.AgentEventListener;
import com.aip.platform.agent.runtime.AgentRuntime;
import com.aip.platform.agent.runtime.AgentRunResult;
import com.aip.platform.agent.runtime.AgentSnapshot;
import com.aip.platform.agent.runtime.AgentToolResult;
import com.aip.platform.agent.runtime.NativeToolCallStrategy;
import com.aip.platform.agent.runtime.PromptToolCallStrategy;
import com.aip.platform.llm.client.LlmClient;
import com.aip.platform.llm.client.LlmMessage;
import com.aip.platform.llm.client.LlmResponse;
import com.aip.platform.llm.client.LlmToolCall;
import com.aip.platform.llm.client.ToolSpec;
import com.aip.platform.llm.entity.LlmModel;
import com.aip.platform.tools.core.ToolHandle;
import com.aip.platform.tools.core.ToolRegistry;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 任务组 7 验收（agent tool-calling / orchestration spec 核心场景）：
 * 7.1 循环：native tool_calls 两次 → 文本；事件回调；resolveForAgent 三形态
 * 7.2 降级策略：```tool 块解析 / 裸 JSON / 无块即答案；多工具顺序回灌
 * 7.3 轮数上限强制收口；幻觉工具；required 校验；结果截断
 */
class AgentRuntimeTest extends LowcodeH2Base {

    private final ObjectMapper mapper = new ObjectMapper();

    private LlmModel model;
    private AgentSnapshot snapshot;
    private AgentRuntime runtime;
    private NativeToolCallStrategy nativeStrategy;
    private PromptToolCallStrategy promptStrategy;
    private RecordingListener listener;
    private List<LlmMessage> sentMessages;
    private List<List<ToolSpec>> sentToolsBatches;

    /** 脚本化 LlmClient 桩：具体类无法 Mockito mock，子类覆写 chat 7 参重载 */
    static class ScriptedLlmClient extends LlmClient {
        final List<LlmResponse> script;
        final List<List<LlmMessage>> sentMessages = new ArrayList<>();
        final List<List<ToolSpec>> sentTools = new ArrayList<>();
        int index = 0;

        ScriptedLlmClient(List<LlmResponse> script) {
            super(new ObjectMapper(), null, null);
            this.script = script;
        }

        @Override
        public LlmResponse chat(LlmModel model, List<LlmMessage> messages, List<ToolSpec> tools,
                                Double temperature, Integer maxTokens, String bizType, String bizId) {
            sentMessages.add(new ArrayList<>(messages));
            sentTools.add(tools);
            return script.get(Math.min(index++, script.size() - 1));
        }
    }

    /** 记录事件顺序的监听器 */
    static class RecordingListener implements AgentEventListener {
        final List<String> events = new ArrayList<>();

        @Override
        public void onToolStart(String toolName, String argsJson) {
            events.add("start:" + toolName);
        }

        @Override
        public void onToolEnd(String toolName, AgentToolResult result) {
            events.add("end:" + toolName + ":" + (result.isSuccess() ? "ok" : "err"));
        }

        @Override
        public void onTextDelta(String delta) {
            events.add("delta:" + delta);
        }

        @Override
        public void onError(String errorMsg) {
            events.add("error:" + errorMsg);
        }
    }

    @BeforeEach
    void initRuntime() {
        model = new LlmModel();
        model.setModelId(1L);
        model.setModelName("test-model");
        snapshot = new AgentSnapshot();
        snapshot.setAgentId(7L);
        snapshot.setSystemPrompt("你是测试助手");
        runtime = new AgentRuntime(null, mapper, 3);
        listener = new RecordingListener();
        sentMessages = new ArrayList<>();
        sentToolsBatches = new ArrayList<>();
    }

    /** native 桩（模型支持 function calling） */
    private ScriptedLlmClient nativeClient(List<LlmResponse> script) {
        ScriptedLlmClient client = new ScriptedLlmClient(script);
        nativeStrategy = new NativeToolCallStrategy(client);
        return client;
    }

    /** 降级桩（模型不支持） */
    private ScriptedLlmClient promptClient(List<LlmResponse> script) {
        ScriptedLlmClient client = new ScriptedLlmClient(script);
        promptStrategy = new PromptToolCallStrategy(client, mapper);
        return client;
    }

    private LlmResponse toolCallsResp(LlmToolCall... calls) {
        return LlmResponse.builder().success(true).content("")
                .finishReason("tool_calls").toolCalls(List.of(calls)).build();
    }

    private LlmResponse textResp(String content) {
        return LlmResponse.builder().success(true).content(content)
                .totalTokens(10).costMs(5).build();
    }

    private List<LlmMessage> baseMessages() {
        List<LlmMessage> messages = new ArrayList<>();
        messages.add(LlmMessage.system("你是测试助手"));
        messages.add(LlmMessage.user("帮我查周报"));
        return messages;
    }

    /** 回显工具：{"text":"x"} → {"echoed":"x"} */
    private ToolHandle echoTool() {
        return new ToolHandle() {
            @Override
            public String name() {
                return "echo";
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
                return "echo";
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

    /** 大输出工具（触发截断） */
    private ToolHandle bigTool() {
        return new ToolHandle() {
            @Override
            public String name() {
                return "big";
            }

            @Override
            public String description() {
                return "大输出";
            }

            @Override
            public String jsonSchema() {
                return "{}";
            }

            @Override
            public String originalRef() {
                return "big";
            }

            @Override
            public String execute(String argsJson) {
                return "x".repeat(50000);
            }
        };
    }

    // ============================ 7.1 native 循环 ============================

    @Test
    void nativeLoopToolThenAnswer() {
        // 脚本：第一轮请求工具 → 第二轮文本答案
        ScriptedLlmClient client = nativeClient(List.of(
                toolCallsResp(LlmToolCall.of("call_1", "echo", "{\"text\":\"周报\"}")),
                textResp("查询完成")));
        AgentRuntime rt = new AgentRuntime(client, mapper, 3);
        List<LlmMessage> messages = baseMessages();
        List<ToolHandle> tools = List.of(echoTool());

        AgentRunResult result = rt.run(snapshot, model, messages, tools, nativeStrategy, listener);

        assertTrue(result.isSuccess(), String.valueOf(result.getErrorMsg()));
        assertEquals("查询完成", result.getAnswer());
        assertEquals(1, result.getToolRecords().size());
        assertEquals("echo", result.getToolRecords().get(0).getName());
        assertTrue(result.getToolRecords().get(0).getArgsJson().contains("周报"));
        assertTrue(result.getToolRecords().get(0).isSuccess());

        // 事件顺序：start → end → （文本增量仅流式链路用，这里不回调）
        assertEquals(List.of("start:echo", "end:echo:ok"), listener.events);

        // 消息回灌形态：assistant(tool_calls) + tool(tool_call_id=call_1, 结果)
        List<LlmMessage> secondRound = client.sentMessages.get(1);
        LlmMessage intent = secondRound.get(secondRound.size() - 2);
        assertEquals(LlmMessage.ROLE_ASSISTANT, intent.getRole());
        assertEquals("call_1", intent.getToolCalls().get(0).getId());
        LlmMessage feedback = secondRound.get(secondRound.size() - 1);
        assertEquals(LlmMessage.ROLE_TOOL, feedback.getRole());
        assertEquals("call_1", feedback.getToolCallId());
        assertTrue(String.valueOf(feedback.getContent()).contains("周报"));

        // native 模式发送了 tools 数组
        List<ToolSpec> firstCall = client.sentTools.get(0);
        assertEquals(1, firstCall.size());
        assertEquals("echo", firstCall.get(0).getName());
        assertTrue(firstCall.get(0).getParametersJson().contains("required"));
    }

    @Test
    void nativeTwoToolCallsInOneResponse() {
        ScriptedLlmClient client = nativeClient(List.of(
                toolCallsResp(
                        LlmToolCall.of("call_a", "echo", "{\"text\":\"甲\"}"),
                        LlmToolCall.of("call_b", "echo", "{\"text\":\"乙\"}")),
                textResp("两个都完成")));
        AgentRuntime rt = new AgentRuntime(client, mapper, 3);

        AgentRunResult result = rt.run(snapshot, model, baseMessages(), List.of(echoTool()),
                nativeStrategy, listener);

        assertTrue(result.isSuccess());
        assertEquals(2, result.getToolRecords().size());
        // 顺序执行（spec: Multiple tool calls in sequence）
        assertEquals(List.of("start:echo", "end:echo:ok", "start:echo", "end:echo:ok"),
                listener.events);
        // 两条 tool 消息回灌
        List<LlmMessage> secondRound = client.sentMessages.get(1);
        long toolMsgs = secondRound.stream()
                .filter(m -> LlmMessage.ROLE_TOOL.equals(m.getRole())).count();
        assertEquals(2, toolMsgs);
    }

    @Test
    void nativeNoToolDirectAnswer() {
        // 无工具绑定：直接单次调用（spec: No tool needed / 现有行为一致）
        ScriptedLlmClient client = nativeClient(List.of(textResp("直接回答")));
        AgentRuntime rt = new AgentRuntime(client, mapper, 3);

        AgentRunResult result = rt.run(snapshot, model, baseMessages(), List.of(),
                nativeStrategy, null);

        assertTrue(result.isSuccess());
        assertEquals("直接回答", result.getAnswer());
        assertEquals(0, result.getToolRecords().size());
        assertEquals(1, client.sentMessages.size());
    }

    // ============================ 7.2 降级策略 ============================

    @Test
    void promptFallbackParsesToolBlock() {
        // 第一轮输出 ```tool 代码块 → 第二轮文本
        ScriptedLlmClient client = promptClient(List.of(
                textResp("```tool\n{\"tool\":\"echo\",\"args\":{\"text\":\"周报\"}}\n```"),
                textResp("基于结果的最终答案")));
        AgentRuntime rt = new AgentRuntime(client, mapper, 3);
        List<LlmMessage> messages = baseMessages();
        List<ToolHandle> tools = List.of(echoTool());

        AgentRunResult result = rt.run(snapshot, model, messages, tools, promptStrategy, null);

        assertTrue(result.isSuccess(), String.valueOf(result.getErrorMsg()));
        assertEquals("基于结果的最终答案", result.getAnswer());
        assertEquals(1, result.getToolRecords().size());
        // 系统提示词被增强（含工具清单与调用格式）
        String enhanced = String.valueOf(client.sentMessages.get(0).get(0).getContent());
        assertTrue(enhanced.contains("echo"), enhanced);
        assertTrue(enhanced.contains("```tool"), enhanced);
        // 降级不发送 tools 参数
        assertNull(client.sentTools.get(0));
        // 结果以 role=user 文本回灌
        List<LlmMessage> secondRound = client.sentMessages.get(1);
        LlmMessage feedback = secondRound.get(secondRound.size() - 1);
        assertEquals(LlmMessage.ROLE_USER, feedback.getRole());
        assertTrue(String.valueOf(feedback.getContent()).contains("周报"));
    }

    @Test
    void promptFallbackParsesBareJson() {
        // 整段就是一个裸 JSON 调用（spec: Parse bare JSON）
        ScriptedLlmClient client = promptClient(List.of(
                textResp("{\"tool\":\"echo\",\"args\":{\"text\":\"裸调用\"}}"),
                textResp("完成")));
        AgentRuntime rt = new AgentRuntime(client, mapper, 3);

        AgentRunResult result = rt.run(snapshot, model, baseMessages(), List.of(echoTool()),
                promptStrategy, null);

        assertTrue(result.isSuccess());
        assertEquals(1, result.getToolRecords().size());
        assertTrue(result.getToolRecords().get(0).getArgsJson().contains("裸调用"));
    }

    @Test
    void promptFallbackNoToolBlockIsAnswer() {
        // 回复不含工具块 → 视为最终答案（spec: No tool call in text）
        ScriptedLlmClient client = promptClient(List.of(
                textResp("这是普通回答，没有工具调用")));
        AgentRuntime rt = new AgentRuntime(client, mapper, 3);

        AgentRunResult result = rt.run(snapshot, model, baseMessages(), List.of(echoTool()),
                promptStrategy, null);

        assertTrue(result.isSuccess());
        assertEquals("这是普通回答，没有工具调用", result.getAnswer());
        assertEquals(0, result.getToolRecords().size());
        assertEquals(1, client.sentMessages.size());
    }

    // ============================ 7.3 边界 ============================

    @Test
    void hallucinatedToolFedBack() {
        // 幻觉工具：不执行，"工具不存在"作为结果回灌（spec: Hallucinated tool）
        ScriptedLlmClient client = nativeClient(List.of(
                toolCallsResp(LlmToolCall.of("call_x", "not_exist", "{}")),
                textResp("好的，改用 echo")));
        AgentRuntime rt = new AgentRuntime(client, mapper, 3);

        AgentRunResult result = rt.run(snapshot, model, baseMessages(), List.of(echoTool()),
                nativeStrategy, null);

        assertTrue(result.isSuccess());
        assertEquals(1, result.getToolRecords().size());
        assertFalse(result.getToolRecords().get(0).isSuccess());
        assertTrue(result.getToolRecords().get(0).getErrorMsg().contains("不存在"));
        // 回灌内容携带不存在提示
        List<LlmMessage> secondRound = client.sentMessages.get(1);
        LlmMessage feedback = secondRound.get(secondRound.size() - 1);
        assertTrue(String.valueOf(feedback.getContent()).contains("not_exist 不存在"));
        assertEquals("call_x", feedback.getToolCallId());
    }

    @Test
    void missingRequiredArgumentFedBack() {
        // required 校验失败：工具未被执行，校验错误回灌（spec: Missing required argument）
        ScriptedLlmClient client = nativeClient(List.of(
                toolCallsResp(LlmToolCall.of("call_r", "echo", "{}")),
                textResp("补上参数重试")));
        AgentRuntime rt = new AgentRuntime(client, mapper, 3);

        AgentRunResult result = rt.run(snapshot, model, baseMessages(), List.of(echoTool()),
                nativeStrategy, null);

        assertTrue(result.isSuccess());
        assertEquals(1, result.getToolRecords().size());
        assertFalse(result.getToolRecords().get(0).isSuccess());
        assertTrue(result.getToolRecords().get(0).getErrorMsg().contains("text 必填"));
        List<LlmMessage> secondRound = client.sentMessages.get(1);
        LlmMessage feedback = secondRound.get(secondRound.size() - 1);
        assertTrue(String.valueOf(feedback.getContent()).contains("text 必填"));
    }

    @Test
    void toolFailureFedBack() {
        // 工具业务失败：原因回灌（spec: Tool execution error is fed back）
        ToolHandle failing = new ToolHandle() {
            @Override
            public String name() {
                return "echo";
            }

            @Override
            public String description() {
                return "失败工具";
            }

            @Override
            public String jsonSchema() {
                return "{}";
            }

            @Override
            public String originalRef() {
                return "echo";
            }

            @Override
            public String execute(String argsJson) {
                throw new com.aip.platform.common.BusinessException("下游超时");
            }
        };
        ScriptedLlmClient client = nativeClient(List.of(
                toolCallsResp(LlmToolCall.of("call_f", "echo", "{}")),
                textResp("已告知用户失败")));
        AgentRuntime rt = new AgentRuntime(client, mapper, 3);

        AgentRunResult result = rt.run(snapshot, model, baseMessages(), List.of(failing),
                nativeStrategy, null);

        assertTrue(result.isSuccess());
        assertEquals(1, result.getToolRecords().size());
        assertFalse(result.getToolRecords().get(0).isSuccess());
        assertTrue(result.getToolRecords().get(0).getErrorMsg().contains("下游超时"));
    }

    @Test
    void largeToolResultTruncated() {
        // 50000 字符结果截断并标记（spec: Large result truncated）
        ScriptedLlmClient client = nativeClient(List.of(
                toolCallsResp(LlmToolCall.of("call_big", "big", "{}")),
                textResp("已读")));
        AgentRuntime rt = new AgentRuntime(client, mapper, 3);

        AgentRunResult result = rt.run(snapshot, model, baseMessages(), List.of(bigTool()),
                nativeStrategy, null);

        assertTrue(result.isSuccess());
        List<LlmMessage> secondRound = client.sentMessages.get(1);
        LlmMessage feedback = secondRound.get(secondRound.size() - 1);
        String content = String.valueOf(feedback.getContent());
        assertTrue(content.length() < 6100, "content len=" + content.length());
        assertTrue(content.contains("已截断"), content.substring(content.length() - 200));
    }

    @Test
    void toolRoundLimitForcesAnswer() {
        // 模型持续请求工具：达到上限后强制收口（spec: Tool round limit reached）
        ScriptedLlmClient client = nativeClient(List.of(
                toolCallsResp(LlmToolCall.of("c1", "echo", "{\"text\":\"1\"}")),
                toolCallsResp(LlmToolCall.of("c2", "echo", "{\"text\":\"2\"}")),
                toolCallsResp(LlmToolCall.of("c3", "echo", "{\"text\":\"3\"}")),
                // 脚本耗尽后所有后续响应复用最后一个 —— 收口调用返回文本
                textResp("被迫作答")));
        AgentRuntime rt = new AgentRuntime(client, mapper, 3);

        AgentRunResult result = rt.run(snapshot, model, baseMessages(), List.of(echoTool()),
                nativeStrategy, null);

        assertTrue(result.isSuccess(), String.valueOf(result.getErrorMsg()));
        assertEquals("被迫作答", result.getAnswer());
        // 工具执行次数恰等于上限 3
        assertEquals(3, result.getToolRecords().size());
        // 收口提示已追加且不再带 tools
        List<LlmMessage> lastCall = client.sentMessages.get(client.sentMessages.size() - 1);
        String lastMsg = String.valueOf(
                lastCall.get(lastCall.size() - 1).getContent());
        assertTrue(lastMsg.contains("不要再调用工具"), lastMsg);
        List<ToolSpec> lastTools = client.sentTools.get(client.sentTools.size() - 1);
        assertNull(lastTools);
    }

    // ============================ resolveForAgent ============================

    @Test
    void resolveForAgentSupportsAllForms() {
        ToolRegistry registry = new ToolRegistry(
                session.getMapper(com.aip.platform.tools.mapper.ToolDefinitionMapper.class),
                List.of(new com.aip.platform.tools.core.HttpPluginToolProvider(mapper)),
                mapper);
        // 数字 toolId 形态
        exec("INSERT INTO tool_definition (tool_code, tool_name, tool_type, description, input_schema, "
                + "config_json, status, del_flag) VALUES ('rfa_echo', '回显', 'CUSTOM_HTTP', "
                + "'回显工具', NULL, '{\"url\":\"http://127.0.0.1:9/x\"}', 0, 0)");
        long toolId = count("SELECT MAX(tool_id) FROM tool_definition");

        // 1. [toolId]
        List<ToolHandle> byId = registry.resolveForAgent("[" + toolId + "]", 7L);
        assertEquals(1, byId.size());
        assertEquals("rfa_echo", byId.get(0).name());

        // 2. [{"type":"CUSTOM_HTTP","refId":...}]——refId 是来源对象ID，CUSTOM_HTTP 无 refId，
        //    用 BUILTIN 形态验证对象引用（插入一条 BUILTIN knowledge_search 由 provider 解析）
        exec("INSERT INTO tool_definition (tool_code, tool_name, tool_type, description, input_schema, "
                + "status, del_flag) VALUES ('knowledge_search', '知识库检索', 'BUILTIN', "
                + "'检索', NULL, 0, 0)");
        List<ToolHandle> byRef = registry.resolveForAgent(
                "[{\"type\":\"BUILTIN\",\"refId\":null}]", 7L);
        // refId null 解析不到对应行 → 跳过（不抛异常）
        assertTrue(byRef.isEmpty());

        // 3. 旧版 ["toolCode"] 字符串形态
        List<ToolHandle> byCode = registry.resolveForAgent("[\"rfa_echo\"]", 7L);
        assertEquals(1, byCode.size());

        // 4. 停用工具跳过（spec: Tool unavailable at runtime）
        exec("UPDATE tool_definition SET status = 1 WHERE tool_id = " + toolId);
        session.clearCache();
        List<ToolHandle> disabled = registry.resolveForAgent("[" + toolId + "]", 7L);
        assertTrue(disabled.isEmpty());

        // 5. 非法 JSON / 空值 → 空列表不抛异常
        assertTrue(registry.resolveForAgent(null, 7L).isEmpty());
        assertTrue(registry.resolveForAgent("not-json", 7L).isEmpty());
        assertTrue(registry.resolveForAgent("[\"不存在的编码\"]", 7L).isEmpty());
    }

    // ============================ 快照构建 ============================

    @Test
    void snapshotFromAgentDefinition() {
        AgentDefinition agent = new AgentDefinition();
        agent.setAgentId(7L);
        agent.setModelId(3L);
        agent.setSystemPrompt("提示词");
        agent.setMode(AgentDefinition.MODE_CHAT);
        agent.setToolsJson("[]");
        AgentSnapshot snap = AgentSnapshot.from(agent);
        assertEquals(7L, snap.getAgentId());
        assertEquals(AgentDefinition.MODE_CHAT, snap.getMode());
        assertFalse(snap.isWorkflowMode());
        agent.setMode(AgentDefinition.MODE_WORKFLOW);
        assertTrue(AgentSnapshot.from(agent).isWorkflowMode());
    }

    @Test
    void modelFailureReturnsFailResult() {
        // 模型调用失败：整体失败并带错误
        ScriptedLlmClient client = nativeClient(List.of(
                LlmResponse.fail("网关 500")));
        AgentRuntime rt = new AgentRuntime(client, mapper, 3);

        AgentRunResult result = rt.run(snapshot, model, baseMessages(), List.of(echoTool()),
                nativeStrategy, listener);

        assertFalse(result.isSuccess());
        assertEquals("网关 500", result.getErrorMsg());
        assertNotNull(result.getCostMs());
        assertTrue(listener.events.isEmpty());
    }
}
