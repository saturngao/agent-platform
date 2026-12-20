package com.aip.platform.agent.runtime;

import com.aip.platform.agent.entity.AgentConversation;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.extern.slf4j.Slf4j;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 会话状态（会话级变量容器，orchestration spec: Conversation variables）
 *
 * <p>变量值按会话持久化于 {@code agent_conversation.variables_json}；
 * 智能体定义中的变量声明（默认值）在读取时兜底合并（spec: Default variable value）。
 * 变量名遵循 {@code conv.inputs.xxx} 命名空间，供提示词渲染与工作流节点引用。</p>
 */
@Slf4j
public class ConversationState {

    private final Map<String, Object> values = new LinkedHashMap<>();
    private final ObjectMapper objectMapper;

    public ConversationState(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    /** 从会话实体恢复（variablesJson 为空时得到空状态） */
    public static ConversationState load(ObjectMapper mapper, AgentConversation conv) {
        ConversationState state = new ConversationState(mapper);
        if (conv == null || conv.getVariablesJson() == null || conv.getVariablesJson().isBlank()) {
            return state;
        }
        try {
            JsonNode node = mapper.readTree(conv.getVariablesJson());
            if (node.isObject()) {
                node.fields().forEachRemaining(e -> state.values.put(e.getKey(),
                        objectMapperValue(e.getValue())));
            }
        } catch (Exception e) {
            log.warn("会话变量解析失败 convId={}：{}", conv == null ? null : conv.getConvId(), e.getMessage());
        }
        return state;
    }

    /** JSON 节点转 Java 值 */
    private static Object objectMapperValue(JsonNode node) {
        if (node == null || node.isNull()) {
            return null;
        }
        if (node.isBoolean()) {
            return node.asBoolean();
        }
        if (node.isInt()) {
            return node.asInt();
        }
        if (node.isLong()) {
            return node.asLong();
        }
        if (node.isDouble()) {
            return node.asDouble();
        }
        return node.asText();
    }

    /** 变量声明默认值合并（定义有、会话无 → 取默认） */
    public void mergeDefaults(String variablesDefineJson) {
        if (variablesDefineJson == null || variablesDefineJson.isBlank()) {
            return;
        }
        try {
            JsonNode defs = objectMapper.readTree(variablesDefineJson);
            if (!defs.isArray()) {
                return;
            }
            for (JsonNode def : defs) {
                String name = def.path("name").asText("");
                if (name.isEmpty() || values.containsKey(name)) {
                    continue;
                }
                JsonNode value = def.get("defaultValue");
                values.put(name, value == null || value.isNull() ? null : objectMapperValue(value));
            }
        } catch (Exception e) {
            log.debug("变量定义解析失败：{}", e.getMessage());
        }
    }

    /** 读变量（无则 null） */
    public Object get(String name) {
        return values.get(name);
    }

    /** 写变量（工作流 conv.inputs.topic 透传回写场景） */
    public void set(String name, Object value) {
        if (name != null && !name.isBlank()) {
            values.put(name, value);
        }
    }

    /** 渲染 {@code {{conv.inputs.xxx}}} 占位符（无值保持原样） */
    public String render(String template) {
        if (template == null || template.isEmpty() || values.isEmpty()) {
            return template;
        }
        String result = template;
        for (Map.Entry<String, Object> entry : values.entrySet()) {
            String placeholder = "{{conv.inputs." + entry.getKey() + "}}";
            if (entry.getValue() != null && result.contains(placeholder)) {
                result = result.replace(placeholder, String.valueOf(entry.getValue()));
            }
        }
        return result;
    }

    /** 序列化为会话 variables_json（null 值字段保留为 null） */
    public String toJson() {
        try {
            ObjectNode node = objectMapper.createObjectNode();
            values.forEach((k, v) -> {
                if (v == null) {
                    node.putNull(k);
                } else if (v instanceof Boolean b) {
                    node.put(k, b);
                } else if (v instanceof Integer i) {
                    node.put(k, i);
                } else if (v instanceof Long l) {
                    node.put(k, l);
                } else if (v instanceof Double d) {
                    node.put(k, d);
                } else {
                    node.put(k, String.valueOf(v));
                }
            });
            return node.toString();
        } catch (Exception e) {
            return "{}";
        }
    }

    public boolean isEmpty() {
        return values.isEmpty();
    }

    /** 变量名集合（保序） */
    public java.util.Set<String> names() {
        return values.keySet();
    }
}
