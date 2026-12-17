package com.aip.platform.workflow.engine.executor;

import cn.hutool.core.util.StrUtil;
import com.aip.platform.workflow.dto.GraphNode;
import com.aip.platform.workflow.engine.NodeData;
import com.aip.platform.workflow.engine.NodeExecutor;
import com.aip.platform.workflow.engine.NodeType;
import com.aip.platform.workflow.engine.WorkflowContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 开始节点执行器（4.11 增强，node-library spec: Start node inputs）
 *
 * <p>data 约定：</p>
 * <ul>
 *   <li>{@code variables}：额外默认变量（Map），入参中已存在的同名变量不会被覆盖</li>
 *   <li>{@code outputs}：声明的输出变量名数组，仅在有配置时按需收集，否则整体返回入参</li>
 *   <li>{@code inputs}（4.11）：入参声明数组，元素 {@code {name, type, required, defaultValue,
 *       description}}——运行时按声明校验（缺必填拒绝、默认值填充、类型校验）</li>
 * </ul>
 *
 * <p>入参声明同时兼容 JSON Schema 对象形态（properties/required）与数组形态（前端表单直出）。</p>
 */
@Slf4j
@Component
public class StartExecutor implements NodeExecutor {

    @Override
    public String getType() {
        return NodeType.START.getCode();
    }

    @Override
    public void execute(GraphNode node, WorkflowContext context) {
        Map<String, Object> data = NodeData.of(node);

        // 入参声明校验与默认值填充（4.11）
        applyInputDeclarations(node, data, context);

        // 入参整体进入变量池
        context.putAllVariables(context.getParams());

        // 节点上配置的默认变量（优先级低于入参）
        Object defaults = data.get("variables");
        if (defaults instanceof Map<?, ?> map) {
            Map<String, Object> extra = new LinkedHashMap<>();
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                extra.put(String.valueOf(entry.getKey()), entry.getValue());
            }
            context.putAllVariables(extra);
        }

        Object output = context.getParams();
        Object declaredOutputs = data.get("outputs");
        if (declaredOutputs instanceof List<?> names && !names.isEmpty()) {
            Map<String, Object> picked = new LinkedHashMap<>();
            for (Object name : names) {
                if (name == null) {
                    continue;
                }
                picked.put(String.valueOf(name), context.getVariable(String.valueOf(name)));
            }
            output = picked;
        }
        context.setNodeOutput(node, output);
        log.debug("开始节点[{}]执行完成，入参keys={}", node.getName(), context.getParams().keySet());
    }

    /**
     * 入参声明处理：缺必填抛业务异常（实例失败）、默认值回填 params、类型宽松校验。
     *
     * <p>声明写在节点 data.inputs（设计器表单形态）或流程 inputSchema（JSON Schema 形态，
     * 由定义服务透传进 data）。sys.* 系统变量不算业务入参，不做校验。</p>
     */
    private void applyInputDeclarations(GraphNode node, Map<String, Object> data, WorkflowContext context) {
        Map<String, InputDecl> declarations = parseDeclarations(data.get("inputs"));
        if (declarations.isEmpty()) {
            return;
        }
        Map<String, Object> params = context.getParams();
        for (InputDecl decl : declarations.values()) {
            Object value = params.get(decl.name);
            if (value == null || (value instanceof String s && s.isBlank())) {
                if (decl.required) {
                    throw new com.aip.platform.common.BusinessException(
                            "工作流缺少必填入参 " + decl.name
                            + "（开始节点[" + node.getName() + "]声明为必填）");
                }
                // 默认值填充（非必填且未提供）
                if (decl.defaultValue != null) {
                    params.put(decl.name, decl.defaultValue);
                }
                continue;
            }
            // 类型校验（宽松：string/number/integer/boolean）
            if (decl.type != null && !decl.type.isEmpty()) {
                String mismatch = typeMismatch(decl.type, value);
                if (mismatch != null) {
                    throw new com.aip.platform.common.BusinessException(
                            "工作流入参 " + decl.name + " 类型不符：期望 " + mismatch
                            + "，实际值：" + StrUtil.maxLength(String.valueOf(value), 50));
                }
            }
        }
    }

    /** 声明解析：数组形态 [{name,type,required,defaultValue}] 与 JSON Schema 对象形态 */
    private Map<String, InputDecl> parseDeclarations(Object raw) {
        Map<String, InputDecl> result = new LinkedHashMap<>();
        if (raw instanceof List<?> list) {
            for (Object item : list) {
                if (item instanceof Map<?, ?> map) {
                    InputDecl decl = fromMap(map);
                    if (decl != null) {
                        result.put(decl.name, decl);
                    }
                }
            }
        } else if (raw instanceof Map<?, ?> schemaMap) {
            // JSON Schema 对象形态：{type:object, required:[...], properties:{name:{type,default}}}
            Object properties = schemaMap.get("properties");
            if (properties instanceof Map<?, ?> props) {
                Object requiredRaw = schemaMap.get("required");
                java.util.Set<String> required = new java.util.HashSet<>();
                if (requiredRaw instanceof List<?> requiredList) {
                    for (Object r : requiredList) {
                        if (r != null) {
                            required.add(String.valueOf(r));
                        }
                    }
                }
                for (Map.Entry<?, ?> entry : props.entrySet()) {
                    String name = String.valueOf(entry.getKey());
                    if (name.isEmpty()) {
                        continue;
                    }
                    InputDecl decl = new InputDecl();
                    decl.name = name;
                    if (entry.getValue() instanceof Map<?, ?> prop) {
                        decl.type = str(prop.get("type"));
                        decl.required = required.contains(name) || truthy(prop.get("required"));
                        decl.defaultValue = prop.get("default");
                    } else {
                        decl.required = required.contains(name);
                    }
                    result.put(name, decl);
                }
            }
        }
        return result;
    }

    private InputDecl fromMap(Map<?, ?> map) {
        Object nameRaw = map.get("name");
        if (nameRaw == null || String.valueOf(nameRaw).isBlank()) {
            return null;
        }
        InputDecl decl = new InputDecl();
        decl.name = String.valueOf(nameRaw).trim();
        decl.type = str(map.get("type"));
        decl.required = truthy(map.get("required"));
        decl.defaultValue = map.get("defaultValue") != null ? map.get("defaultValue") : map.get("default");
        return decl;
    }

    /** 宽容布尔解析：Boolean / "true"/"1" / 数字 1 */
    private boolean truthy(Object value) {
        if (value instanceof Boolean b) {
            return b;
        }
        if (value instanceof Number n) {
            return n.intValue() == 1;
        }
        String text = String.valueOf(value);
        return "true".equalsIgnoreCase(text) || "1".equals(text);
    }

    private String str(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }

    /** 返回 null 表示匹配，否则返回「期望类型」 */
    private String typeMismatch(String declared, Object value) {
        return switch (declared.toLowerCase()) {
            case "string" -> value instanceof String ? null : "string";
            case "number" -> value instanceof Number ? null : "number";
            case "integer" -> value instanceof Integer || value instanceof Long ? null : "integer";
            case "boolean" -> value instanceof Boolean ? null : "boolean";
            default -> null;
        };
    }

    /** 入参声明（设计器表单形态） */
    private static class InputDecl {
        String name;
        String type;
        boolean required;
        Object defaultValue;
    }
}
