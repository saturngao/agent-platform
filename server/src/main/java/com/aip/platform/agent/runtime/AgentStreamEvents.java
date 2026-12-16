package com.aip.platform.agent.runtime;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 流式对话 JSON 事件编码器（7.7，spec: Streaming reply）
 *
 * <p>SSE 事件格式（每条 data 一行 JSON）：工具阶段推调用状态，最终答案阶段推
 * 文本增量，结束推 done（携带消息ID与耗时），出错推 error 后仍以 done 收口
 * （保证连接正常关闭）：</p>
 * <pre>
 * {"type":"tool_start","tool":"echo","args":"{\"text\":\"x\"}"}
 * {"type":"tool_end","tool":"echo","success":true,"result":"...","costMs":12}
 * {"type":"text_delta","text":"回答片段"}
 * {"type":"done","messageId":123,"content":"完整答案","costMs":890}
 * {"type":"error","message":"错误原因"}
 * </pre>
 */
@Slf4j
@RequiredArgsConstructor
public class AgentStreamEvents {

    /** 工具结果在事件中截断的最大字符数（完整结果见 agent_message.tool_results_json） */
    static final int EVENT_RESULT_MAX_CHARS = 300;

    private final ObjectMapper objectMapper;

    public String toolStart(String toolName, String argsJson) {
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("type", "tool_start");
        event.put("tool", toolName);
        event.put("args", argsJson);
        return encode(event);
    }

    public String toolEnd(String toolName, AgentToolResult result) {
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("type", "tool_end");
        event.put("tool", toolName);
        event.put("success", result.isSuccess());
        if (result.isSuccess()) {
            event.put("result", truncate(result.getResultJson(), EVENT_RESULT_MAX_CHARS));
            event.put("truncated", result.isTruncated());
        } else {
            event.put("error", truncate(result.getErrorMsg(), EVENT_RESULT_MAX_CHARS));
        }
        event.put("costMs", result.getCostMs());
        return encode(event);
    }

    public String textDelta(String delta) {
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("type", "text_delta");
        event.put("text", delta);
        return encode(event);
    }

    public String done(Long messageId, String content, Integer costMs) {
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("type", "done");
        event.put("messageId", messageId);
        event.put("content", content == null ? "" : content);
        event.put("costMs", costMs == null ? 0 : costMs);
        return encode(event);
    }

    public String error(String message) {
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("type", "error");
        event.put("message", message == null ? "智能体运行失败" : message);
        return encode(event);
    }

    private String encode(Map<String, Object> event) {
        try {
            return objectMapper.writeValueAsString(event);
        } catch (Exception e) {
            // 序列化失败兜底：一条最小错误事件（SSE data 不允许裸换行，这里也是单行）
            return "{\"type\":\"error\",\"message\":\"事件序列化失败\"}";
        }
    }

    private String truncate(String text, int max) {
        if (text == null) {
            return null;
        }
        return text.length() <= max ? text : text.substring(0, max) + "…";
    }
}
