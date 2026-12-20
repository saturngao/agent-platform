package com.aip.platform.workflow.engine.executor;

import cn.hutool.core.util.StrUtil;
import com.aip.platform.common.BusinessException;
import com.aip.platform.tools.core.ToolHandle;
import com.aip.platform.tools.core.ToolRegistry;
import com.aip.platform.workflow.dto.GraphNode;
import com.aip.platform.workflow.engine.NodeData;
import com.aip.platform.workflow.engine.NodeExecutor;
import com.aip.platform.workflow.engine.NodeType;
import com.aip.platform.workflow.engine.WorkflowContext;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Map;

@Slf4j
@Component
public class ToolExecutor implements NodeExecutor {

    private final ToolRegistry toolRegistry;
    private final ObjectMapper objectMapper;

    public ToolExecutor(ToolRegistry toolRegistry, ObjectMapper objectMapper) {
        this.toolRegistry = toolRegistry;
        this.objectMapper = objectMapper;
    }

    @Override
    public String getType() {
        return NodeType.TOOL.getCode();
    }

    @Override
    public void execute(GraphNode node, WorkflowContext context) {
        Map<String, Object> data = NodeData.of(node);
        Long toolId = NodeData.toLong(data.get("toolId"));
        if (toolId == null) {
            throw new BusinessException("工具节点[" + node.getName() + "]未配置 toolId");
        }

        ToolHandle tool = toolRegistry.resolve(toolId);

        // 参数渲染：Map 值逐项渲染（纯占位符保留原始类型）
        Map<String, Object> params = new java.util.LinkedHashMap<>();
        Object rawParams = data.get("params");
        if (rawParams instanceof Map<?, ?> map) {
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                String key = String.valueOf(entry.getKey());
                Object value = entry.getValue();
                if (value instanceof String text) {
                    params.put(key, resolvePlain(context, text));
                } else {
                    params.put(key, value);
                }
            }
        }

        // Schema 校验（必填缺失 / 类型不符 -> 指出字段）
        JsonSchemaValidator.validate(node, tool.name(), tool.jsonSchema(), params, objectMapper);

        // 执行
        String argsJson = writeJson(params);
        long start = System.currentTimeMillis();
        String result = tool.execute(argsJson);
        context.setNodeOutput(node, parseResult(result));
        log.debug("工具节点[{}]完成，工具={} 耗时={}ms", node.getName(), tool.name(),
                System.currentTimeMillis() - start);
    }

    /** 纯占位符取原始值，否则按模板渲染字符串 */
    private Object resolvePlain(WorkflowContext context, String text) {
        String trimmed = text.trim();
        if (trimmed.startsWith("{{" ) && trimmed.endsWith("}}")) {
            return context.getVariable(trimmed.substring(2, trimmed.length() - 2).trim());
        }
        return context.render(text);
    }

    private String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            throw new BusinessException("工具入参序列化失败：" + e.getMessage());
        }
    }

    private Object parseResult(String result) {
        if (StrUtil.isBlank(result)) {
            return null;
        }
        try {
            return objectMapper.readValue(result, Object.class);
        } catch (Exception ignored) {
            return result;
        }
    }

    static final class JsonSchemaValidator {
        private JsonSchemaValidator() {
        }

        static void validate(GraphNode node, String toolName, String schemaJson,
                             Map<String, Object> params, ObjectMapper objectMapper) {
            if (StrUtil.isBlank(schemaJson)) {
                return;
            }
            JsonNode schema;
            try {
                schema = objectMapper.readTree(schemaJson);
            } catch (Exception e) {
                log.warn("工具[{}]入参 Schema 非法，跳过校验：{}", toolName, e.getMessage());
                return;
            }
            JsonNode properties = schema.path("properties");
            JsonNode required = schema.path("required");

            if (required.isArray()) {
                for (JsonNode field : required) {
                    String name = field.asText();
                    Object value = params.get(name);
                    if (value == null || (value instanceof String s && s.isBlank())) {
                        throw new BusinessException("工具节点[" + node.getName() + "]调用工具[" + toolName
                                + "]缺少必填参数：" + name);
                    }
                }
            }
            if (properties.isObject()) {
                for (Map.Entry<String, JsonNode> prop : properties.properties()) {
                    Object value = params.get(prop.getKey());
                    if (value == null) {
                        continue;
                    }
                    String type = prop.getValue().path("type").asText("");
                    String mismatch = typeMismatch(type, value);
                    if (mismatch != null) {
                        throw new BusinessException("工具节点[" + node.getName() + "]调用工具[" + toolName
                                + "]参数[" + prop.getKey() + "]类型不符：期望 " + mismatch);
                    }
                }
            }
        }

        private static String typeMismatch(String declared, Object value) {
            return switch (declared) {
                case "string" -> value instanceof String ? null : "string";
                case "number" -> value instanceof Number ? null : "number";
                case "integer" -> value instanceof Integer || value instanceof Long ? null : "integer";
                case "boolean" -> value instanceof Boolean ? null : "boolean";
                default -> null;
            };
        }
    }
}