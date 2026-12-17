package com.aip.platform.workflow.engine;

import com.aip.platform.workflow.dto.GraphNode;
import com.aip.platform.workflow.entity.WfInstance;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.Getter;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 工作流运行上下文
 *
 * <p>承载一次实例运行期间的全部可变状态：入参、各节点输出变量、token 累计、执行路径、
 * 条件节点决定的下一个节点ID，以及结束节点的最终输出。</p>
 *
 * <p>变量解析采用双层结构（D3）：</p>
 * <ul>
 *   <li>{@code nodeOutputs}：{@code Map<nodeId, Object>}，每个节点的输出，一等公民</li>
 *   <li>{@code variables}：扁平 key（入参 + outputVar 别名 + nodeId 别名），旧写法兼容</li>
 * </ul>
 * <p>resolve 顺序：系统变量/循环变量 → nodeId.output 路径 → 完整 key 命中 → 首段命中下钻 → null。</p>
 */
@Slf4j
public class WorkflowContext {

    /** 变量占位符：{{varName}} 或 {{obj.field}} */
    private static final Pattern PLACEHOLDER = Pattern.compile("\\{\\{\\s*([A-Za-z0-9_.\\-]+)\\s*\\}\\}");

    private final ObjectMapper objectMapper;

    /** 当前运行实例 */
    @Getter
    private final WfInstance instance;

    /** 流程入参（原始值，不再修改） */
    @Getter
    private final Map<String, Object> params;

    /** 运行期变量：入参 + 各节点输出（扁平 key：outputVar 别名 + nodeId） */
    @Getter
    private final Map<String, Object> variables = new LinkedHashMap<>();

    /** 节点输出表：nodeId → 输出值（一等公民，{{nodeId.output.path}} 引用） */
    @Getter
    private final Map<String, Object> nodeOutputs = new LinkedHashMap<>();

    /** 父上下文（循环子图执行时非空，子上下文读变量时穿透到父级） */
    @Getter
    private final WorkflowContext parent;

    /** 执行路径（栈） */
    @Getter
    private final Deque<String> nodePath = new ArrayDeque<>();

    /** token 累计（仅根上下文计数） */
    @Getter
    private int tokenTotal;

    /** 条件节点决定的下一个节点ID（旧画布兼容：唯一后继） */
    @Getter
    @Setter
    private String nextNodeId;

    /**
     * 命中的分支出口（形如 branch_0 / branch_default）
     *
     * <p>只在「分支没手写 target、靠画布连线决定走向」时使用：
     * ConditionExecutor 判断出命中哪个分支后把出口编号放在这里，
     * 引擎再据此找到该出口拖出的那条连线。</p>
     */
    @Getter
    @Setter
    private String nextHandle;

    /** 结束节点产出的最终输出 */
    @Getter
    @Setter
    private String finalOutput;

    /** 最近一次节点输出（用于回写 wf_node_run.output_data） */
    @Getter
    @Setter
    private Object lastOutput;

    /** 最近一次调用使用的大模型ID（用于回写 wf_node_run.model_id） */
    @Getter
    @Setter
    private Long lastModelId;

    /** 快照携带的技能ID列表（versioning spec：null=未知回退查绑定表，非 null=快照冻结值） */
    @Getter
    @Setter
    private List<Long> snapshotSkillIds;

    public WorkflowContext(WfInstance instance, Map<String, Object> params, ObjectMapper objectMapper) {
        this(instance, params, objectMapper, null);
    }

    /** 子上下文构造（循环体执行）：继承父变量快照，写入不回传父级 */
    public WorkflowContext(WfInstance instance, Map<String, Object> params, ObjectMapper objectMapper,
                           WorkflowContext parent) {
        this.instance = instance;
        this.objectMapper = objectMapper;
        this.params = params == null ? new LinkedHashMap<>() : new LinkedHashMap<>(params);
        this.parent = parent;
    }

    // ============================ 变量操作 ============================

    /** 放入变量（扁平 key） */
    public void putVariable(String name, Object value) {
        if (name == null) {
            return;
        }
        variables.put(name, value);
    }

    /** 批量放入变量（已存在的不覆盖） */
    public void putAllVariables(Map<String, Object> source) {
        if (source == null) {
            return;
        }
        for (Map.Entry<String, Object> entry : source.entrySet()) {
            if (!variables.containsKey(entry.getKey())) {
                variables.put(entry.getKey(), entry.getValue());
            }
        }
    }

    /** 读取变量，支持 a.b.c 形式的路径（含 nodeId.output.* 与 sys.* 系统变量） */
    public Object getVariable(String name) {
        return resolve(name);
    }

    /** 累计 token（子上下文透传到根上下文） */
    public void addTokens(Integer tokens) {
        if (tokens != null && tokens > 0) {
            if (parent != null) {
                parent.addTokens(tokens);
            } else {
                tokenTotal += tokens;
            }
        }
    }

    /** 根上下文（token 计数、最终输出都在根上） */
    public WorkflowContext root() {
        return parent == null ? this : parent.root();
    }

    /**
     * 写入节点输出：{@code nodeOutputs[nodeId]} + {@code variables[outputVar]}（配了 outputVar 时）+
     * {@code variables[nodeId]}，三处同步（D3：旧写法 {{outputVar}} 与 {{nodeId}} 都命中）
     *
     * @param node  画布节点
     * @param value 输出值
     */
    public void setNodeOutput(GraphNode node, Object value) {
        String key = null;
        if (node != null && node.getData() != null) {
            Object outputVar = node.getData().get("outputVar");
            if (outputVar != null) {
                String text = String.valueOf(outputVar).trim();
                if (!text.isEmpty()) {
                    key = text;
                }
            }
        }
        String nodeId = node == null ? "output" : node.getId();
        setNodeOutput(nodeId, key, value);
    }

    /**
     * 写入节点输出（按变量名直接写入，别名可为空）
     *
     * @param nodeId   节点ID（nodeOutputs 主 key）
     * @param alias    outputVar 别名（可为 null，无别名时只写 nodeId 两处）
     * @param value    输出值
     */
    public void setNodeOutput(String nodeId, String alias, Object value) {
        if (nodeId == null) {
            return;
        }
        nodeOutputs.put(nodeId, value);
        variables.put(nodeId, value);
        if (alias != null && !alias.isEmpty() && !alias.equals(nodeId)) {
            variables.put(alias, value);
        }
        lastOutput = value;
    }

    /** 旧签名兼容：按变量名直接写入（nodeId 作为 key，无别名语义） */
    public void setNodeOutput(String nodeId, Object value) {
        setNodeOutput(nodeId, null, value);
    }

    /** 取出并清空条件节点设置的下一个节点ID */
    public String takeNextNodeId() {
        String id = nextNodeId;
        nextNodeId = null;
        return id;
    }

    /** 取出并清空「命中的分支出口」，语义同 takeNextNodeId */
    public String takeNextHandle() {
        String handle = nextHandle;
        nextHandle = null;
        return handle;
    }

    // ============================ 模板渲染 ============================

    /**
     * 渲染模板：把 {{varName}} 替换为变量值字符串
     *
     * <p>Map / List 等复杂对象转为 JSON 字符串；找不到变量时保留原样并输出 warn 日志（不抛异常）。</p>
     *
     * @param template 模板
     * @return 渲染结果，模板为空返回原值
     */
    public String render(String template) {
        if (template == null) {
            return null;
        }
        if (template.isEmpty()) {
            return template;
        }
        Matcher matcher = PLACEHOLDER.matcher(template);
        StringBuffer buffer = new StringBuffer();
        while (matcher.find()) {
            String expr = matcher.group(1);
            Object value = resolve(expr);
            if (value == null) {
                log.warn("工作流变量[{}]不存在，占位符保持原样", expr);
                matcher.appendReplacement(buffer, Matcher.quoteReplacement(matcher.group(0)));
            } else {
                matcher.appendReplacement(buffer, Matcher.quoteReplacement(stringify(value)));
            }
        }
        matcher.appendTail(buffer);
        return buffer.toString();
    }

    /**
     * 变量解析（variable-system spec 优先级：命名空间路径 → 完整扁平 key → 扁平嵌套路径）：
     * <ol>
     *   <li>首段为已执行节点 nodeId（非 sys/conv 保留前缀）：读 {@code nodeOutputs} 下钻；
     *       第二段为 {@code output} 时视为命名空间标记跳过（{@code nodeId.output.path}），
     *       否则直接从输出下钻（{@code nodeId.path}，spec 优先级场景）</li>
     *   <li>完整 expr 命中 {@code variables} 扁平 key（旧写法 {{summary}}、{{sys.instanceId}}）</li>
     *   <li>首段命中 {@code variables} 扁平 key → 下钻（旧写法 {{a.b.c}}、{{conv.inputs.topic}}）</li>
     *   <li>都不命中 → null（渲染保留占位符）</li>
     * </ol>
     * 子上下文：本级未命中时穿透到父上下文继续查找。
     */
    private Object resolve(String expr) {
        if (expr == null || expr.isEmpty()) {
            return null;
        }
        Object local = resolveLocal(expr);
        if (local != null) {
            return local;
        }
        return parent == null ? null : parent.resolve(expr);
    }

    private Object resolveLocal(String expr) {
        String[] parts = expr.split("\\.");
        // sys / conv 为系统保留命名空间，不走节点引用
        boolean reservedPrefix = "sys".equals(parts[0]) || "conv".equals(parts[0]);
        // 1. 首段为已执行节点 → nodeOutputs 下钻（spec：命名空间路径优先于扁平变量）
        if (parts.length >= 2 && !reservedPrefix && nodeOutputs.containsKey(parts[0])) {
            Object current = nodeOutputs.get(parts[0]);
            int start = "output".equals(parts[1]) ? 2 : 1;
            for (int i = start; i < parts.length && current != null; i++) {
                current = readProperty(current, parts[i]);
            }
            return current;
        }
        // 2. 完整 key 命中（旧写法 {{summary}} / {{sys.instanceId}}）
        if (variables.containsKey(expr)) {
            return variables.get(expr);
        }
        // 3. 首段命中扁平 key → 下钻（旧写法 {{a.b.c}} / {{conv.inputs.topic}}，conv 存为嵌套 Map）
        if (parts.length >= 2 && variables.containsKey(parts[0])) {
            Object current = variables.get(parts[0]);
            for (int i = 1; i < parts.length && current != null; i++) {
                current = readProperty(current, parts[i]);
            }
            return current;
        }
        return null;
    }

    /** 从 Map / List 中按 key 或下标取值 */
    private Object readProperty(Object source, String key) {
        if (source instanceof Map<?, ?> map) {
            return map.get(key);
        }
        if (source instanceof List<?> list) {
            try {
                int index = Integer.parseInt(key.trim());
                if (index >= 0 && index < list.size()) {
                    return list.get(index);
                }
            } catch (NumberFormatException ignored) {
                // 非数字下标，返回 null
            }
            return null;
        }
        return null;
    }

    /** 对象转字符串：字符串原样，复杂对象转 JSON */
    public String stringify(Object value) {
        if (value == null) {
            return "";
        }
        if (value instanceof String text) {
            return String.valueOf(text);
        }
        if (value instanceof Number || value instanceof Boolean || value instanceof Character) {
            return String.valueOf(value);
        }
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            log.warn("变量序列化失败，降级为 toString: {}", e.getMessage());
            return String.valueOf(value);
        }
    }
}
