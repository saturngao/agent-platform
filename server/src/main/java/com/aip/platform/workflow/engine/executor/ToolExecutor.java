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

/**
 * 工具节点执行器（4.4，node-library spec: Tool node）
 *
 * <p>data 约定：{@code toolId}（工具中心注册的工具ID）、{@code params}（入参 Map，值支持变量渲染）、
 * {@code outputVar}。执行链：ToolRegistry.resolve(toolId) → 参数渲染 → 按 Schema 校验 →
 * ToolHandle.execute → 输出解析为对象。</p>
 *
 * <ul>
 *   <li>工具停用 → 节点失败并提示已停用（registry 校验）</li>
 *   <li>参数不符合 Schema → 节点失败并指出不符合的字段</li>
 *   <li>返回结果解析为 JSON 对象，失败原样文本输出</li>
 * </ul>
 */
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

        // 参数渲染：Map 值逐项渲染（纯占位符 {{x}} 保留原始类型）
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

        // Schema 校验（必填缺失 / 类型不符 → 指出字段）
        JsonSchemaValidator.validate(node, tool.name(), tool.jsonSchema(), params, objectMapper);

        // 执行
        String argsJson = writeJson(params);
        long start = System.currentTimeMillis();
        String result = tool.execute(argsJson);
        context.setNodeOutput(node, parseResult(result));
        log.debug("工具节点[{}]完成，工具={} 耗时={}ms", node.getName(), tool.name(),
                System.currentTimeMillis() - start);
    }

    /** 纯占位符（{{x}}）取原始值，否则按模板渲染字符串 */
    private Object resolvePlain(WorkflowContext context, String text) {
        String trimmed = text.trim();
        if (trimmed.startsWith("{{") && trimmed.endsWith("}}") && trimmed.indexOf("}}", 2) == trimmed.length() - 2) {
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

    /** 结果解析：合法 JSON 转 Map/List，否则原样字符串 */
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

    /**
     * 轻量 JSON Schema 校验（object 节点：required + 基本类型）
     *
     * <p>覆盖工具入参声明的常见形态：{@code {"type":"object","required":[...],
     * "properties":{"name":{"type":"string"}}}}。additional/enum 等高级特性不做限制，
     * 宽松校验（spec 只要求指出必填缺失与类型不符）。</p>
     */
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

            // 必填校验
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
            // 类型校验（宽松：仅 string/number/integer/boolean 四类，其它类型不限制）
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

        /** 返回 null 表示匹配，否则返回「期望类型描述」 */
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
