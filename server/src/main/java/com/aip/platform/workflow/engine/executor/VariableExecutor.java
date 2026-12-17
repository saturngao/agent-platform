package com.aip.platform.workflow.engine.executor;

import cn.hutool.core.util.StrUtil;
import com.aip.platform.common.BusinessException;
import com.aip.platform.workflow.dto.GraphNode;
import com.aip.platform.workflow.engine.NodeData;
import com.aip.platform.workflow.engine.NodeExecutor;
import com.aip.platform.workflow.engine.NodeType;
import com.aip.platform.workflow.engine.WorkflowContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 变量节点执行器（4.5，node-library spec: Variable node）
 *
 * <p>data 约定：</p>
 * <ul>
 *   <li>{@code operation}：{@code assign}（赋值，默认）/ {@code aggregate}（聚合）</li>
 *   <li>{@code assign} 模式：{@code value}（值表达式，支持渲染）、{@code target}
 *       （目标变量名，支持 {@code conv.inputs.<name>} 写会话变量）</li>
 *   <li>{@code aggregate} 模式：{@code source}（来源表达式，渲染/纯占位符取数组）、
 *       {@code aggType}（{@code join/sum/count/first/last}）、{@code separator}
 *       （join 分隔符，默认逗号）、{@code target}</li>
 * </ul>
 *
 * <p>输出 = 变量值本身；同时写入 {@code target} 指定变量。会话变量语义：
 * {@code target=conv.inputs.<name>} 时写入上下文嵌套 Map（变量池 {@code conv.inputs}），
 * 供工作流模式智能体后续轮次读取（7.5 WorkflowModeRunner 透传到 params）。</p>
 */
@Slf4j
@Component
public class VariableExecutor implements NodeExecutor {

    @Override
    public String getType() {
        return NodeType.VARIABLE.getCode();
    }

    @Override
    public void execute(GraphNode node, WorkflowContext context) {
        Map<String, Object> data = NodeData.of(node);
        String operation = NodeData.str(data.get("operation"));
        if (operation.isEmpty()) {
            operation = "assign";
        }
        String target = NodeData.str(data.get("target"));

        Object value;
        if ("aggregate".equalsIgnoreCase(operation)) {
            value = aggregate(node, context, data);
        } else {
            value = assign(node, context, data);
        }

        // 目标写入（未配置 target 时仅输出，输出名走 outputVar）
        if (!target.isEmpty()) {
            writeTarget(context, target, value);
        }
        context.setNodeOutput(node, value);
        log.debug("变量节点[{}]{} 完成", node.getName(), operation);
    }

    // ============================ 赋值 ============================

    /** 渲染值：纯占位符保留原始类型，否则按模板渲染 */
    private Object assign(GraphNode node, WorkflowContext context, Map<String, Object> data) {
        Object rawValue = data.get("value");
        if (rawValue == null) {
            throw new BusinessException("变量节点[" + node.getName() + "]assign 模式必须配置 value");
        }
        if (rawValue instanceof String text) {
            return resolvePlain(context, text);
        }
        return rawValue;
    }

    // ============================ 聚合 ============================

    /** 聚合：join/sum/count/first/last，来源为数组（纯占位符保留 List 类型） */
    private Object aggregate(GraphNode node, WorkflowContext context, Map<String, Object> data) {
        String source = NodeData.str(data.get("source"));
        if (source.isEmpty()) {
            throw new BusinessException("变量节点[" + node.getName() + "]aggregate 模式必须配置 source（数组来源）");
        }
        List<?> list = resolveList(context, source);
        String aggType = NodeData.str(data.get("aggType"));
        if (aggType.isEmpty()) {
            aggType = "join";
        }
        switch (aggType.toLowerCase()) {
            case "join" -> {
                String separator = NodeData.str(data.get("separator"));
                if (separator.isEmpty()) {
                    separator = ",";
                }
                return join(list, separator, context);
            }
            case "sum" -> {
                return sum(node, list);
            }
            case "count" -> {
                return list.size();
            }
            case "first" -> {
                return list.isEmpty() ? null : list.get(0);
            }
            case "last" -> {
                return list.isEmpty() ? null : list.get(list.size() - 1);
            }
            default -> throw new BusinessException("变量节点[" + node.getName()
                    + "]不支持的聚合方式：" + aggType + "（可选 join/sum/count/first/last）");
        }
    }

    /** 来源数组：纯占位符直接取变量（保留 List），字符串先渲染再按 JSON 解析，本身就是 List 直接用 */
    private List<?> resolveList(WorkflowContext context, String source) {
        Object value;
        String expr = source.trim();
        if (expr.startsWith("{{") && expr.endsWith("}}") && expr.indexOf("}}", 2) == expr.length() - 2) {
            value = context.getVariable(expr.substring(2, expr.length() - 2).trim());
        } else {
            value = context.getVariable(expr);
            if (value == null) {
                value = context.render(expr);
            }
        }
        if (value instanceof List<?> list) {
            return list;
        }
        if (value instanceof String text) {
            try {
                Object parsed = new com.fasterxml.jackson.databind.ObjectMapper().readValue(text, Object.class);
                if (parsed instanceof List<?> list) {
                    return list;
                }
            } catch (Exception ignored) {
                // 落到统一错误
            }
        }
        throw new BusinessException("变量节点聚合来源不是数组：" + source);
    }

    /** join：元素字符串化后拼接（复杂对象 JSON 序列化） */
    private String join(List<?> list, String separator, WorkflowContext context) {
        List<String> parts = new ArrayList<>(list.size());
        for (Object item : list) {
            parts.add(item == null ? "" : context.stringify(item));
        }
        return String.join(separator, parts);
    }

    /** sum：数值求和（非数值元素报错指出） */
    private Object sum(GraphNode node, List<?> list) {
        boolean hasDouble = false;
        long longSum = 0;
        double doubleSum = 0;
        for (Object item : list) {
            Double num = toNumber(item);
            if (num == null) {
                throw new BusinessException("变量节点[" + node.getName()
                        + "]sum 聚合遇到非数值元素：" + item);
            }
            longSum += num.longValue();
            doubleSum += num;
            if (num != num.longValue()) {
                hasDouble = true;
            }
        }
        return hasDouble ? doubleSum : longSum;
    }

    private Double toNumber(Object value) {
        if (value instanceof Number number) {
            return number.doubleValue();
        }
        if (value instanceof String text) {
            try {
                return Double.valueOf(text.trim());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    // ============================ 目标写入 ============================

    /**
     * 目标写入：
     * <ul>
     *   <li>{@code conv.inputs.<name>}：写入会话变量（变量池 conv 嵌套 Map，工作流模式跨轮次读取）</li>
     *   <li>其它：直接写扁平变量</li>
     * </ul>
     */
    private void writeTarget(WorkflowContext context, String target, Object value) {
        if (target.startsWith("conv.inputs.")) {
            String name = target.substring("conv.inputs.".length()).trim();
            if (name.isEmpty() || name.contains(".")) {
                throw new BusinessException("会话变量名不合法（仅支持单级名称）：" + target);
            }
            @SuppressWarnings("unchecked")
            Map<String, Object> conv = (Map<String, Object>) context.getVariables()
                    .computeIfAbsent("conv", k -> new java.util.LinkedHashMap<String, Object>());
            if (!(conv instanceof Map)) {
                throw new BusinessException("conv 变量已被非 Map 值占用：" + conv);
            }
            ((Map<String, Object>) conv).put(name, value);
            // 同步根上下文（循环子图里写入时也落在根上，跨轮次可见）
            if (context.getParent() != null) {
                context.root().getVariables().put("conv", conv);
            }
            return;
        }
        context.putVariable(target, value);
    }

    /** 纯占位符（{{x}}）取原始值，否则按模板渲染字符串 */
    private Object resolvePlain(WorkflowContext context, String text) {
        String trimmed = text.trim();
        if (trimmed.startsWith("{{") && trimmed.endsWith("}}") && trimmed.indexOf("}}", 2) == trimmed.length() - 2) {
            return context.getVariable(trimmed.substring(2, trimmed.length() - 2).trim());
        }
        return context.render(trimmed);
    }
}
