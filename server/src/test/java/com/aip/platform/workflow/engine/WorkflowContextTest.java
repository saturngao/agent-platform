package com.aip.platform.workflow.engine;

import com.aip.platform.workflow.dto.GraphNode;
import com.aip.platform.workflow.entity.WfInstance;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * 任务 2.3 验收：WorkflowContext 双层解析（nodeOutputs + outputVar 别名 + 五步解析顺序）
 *
 * <p>覆盖 variable-system spec 全部场景：命名空间引用、旧扁平写法、优先级、
 * 缺失占位符保留、复杂值序列化、循环作用域、系统变量、会话变量。</p>
 */
class WorkflowContextTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    private WorkflowContext newContext(Map<String, Object> params) {
        WfInstance instance = new WfInstance();
        instance.setInstanceId(100L);
        return new WorkflowContext(instance, params, objectMapper);
    }

    private static GraphNode node(String id, String outputVar) {
        GraphNode node = new GraphNode();
        node.setId(id);
        node.setType("code");
        node.setName(id);
        if (outputVar != null) {
            node.setData(new LinkedHashMap<>(Map.of("outputVar", outputVar)));
        }
        return node;
    }

    // ==================== 命名空间引用（spec: Namespaced node output reference） ====================

    @Test
    void referenceFullOutput() {
        WorkflowContext context = newContext(Map.of());
        context.setNodeOutput(node("llm_1", null), "总结文本");
        assertEquals("前缀 总结文本 后缀", context.render("前缀 {{llm_1.output}} 后缀"));
    }

    @Test
    void referenceNestedField() {
        WorkflowContext context = newContext(Map.of());
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("data", Map.of("items", List.of(Map.of("name", "A"))));
        context.setNodeOutput(node("http_1", null), body);
        assertEquals("A", context.render("{{http_1.output.data.items.0.name}}"));
    }

    // ==================== 旧扁平写法（spec: Flat legacy reference compatibility） ====================

    @Test
    void referenceByOutputVar() {
        WorkflowContext context = newContext(Map.of());
        context.setNodeOutput(node("llm_1", "summary"), "输出内容");
        assertEquals("输出内容", context.render("{{summary}}"));
    }

    @Test
    void referenceByNodeId() {
        WorkflowContext context = newContext(Map.of());
        context.setNodeOutput(node("code_2", null), "值");
        assertEquals("值", context.render("{{code_2}}"));
    }

    // ==================== 优先级（spec: Reference precedence） ====================

    @Test
    void namespacedWinsOverFlat() {
        WorkflowContext context = newContext(Map.of());
        // 节点 a 输出 {b:"node_value"}，同时 variables 里有扁平 a.b
        Map<String, Object> output = new LinkedHashMap<>();
        output.put("b", "node_value");
        context.setNodeOutput(node("a", null), output);
        context.putVariable("a.b", "flat_value");
        // D3 顺序：命名空间（nodeId.output）→ 完整 key → 扁平嵌套
        // {{a.b}}：首段 a 是节点但第二段不是 output → 走扁平嵌套？
        // spec：存在节点 a 时 {{a.b}} 解析为节点 a 输出的字段 b
        assertEquals("node_value", context.render("{{a.b}}"));
    }

    // ==================== 缺失变量（spec: Missing reference handling） ====================

    @Test
    void unknownVariableKeptAsIs() {
        WorkflowContext context = newContext(Map.of());
        assertEquals("{{not_exist}}", context.render("{{not_exist}}"));
    }

    @Test
    void referencedNodeNotExecuted() {
        WorkflowContext context = newContext(Map.of());
        // llm_skipped 未执行 → nodeOutputs 无记录 → 保留占位符
        assertEquals("{{llm_skipped.output}}", context.render("{{llm_skipped.output}}"));
    }

    // ==================== 复杂值序列化（spec: Complex value serialization） ====================

    @Test
    void objectReferenceSerializedAsJson() {
        WorkflowContext context = newContext(Map.of());
        context.setNodeOutput(node("n1", null), Map.of("a", 1));
        assertEquals("{\"a\":1}", context.render("{{n1.output}}"));
    }

    @Test
    void numberAndBooleanLiteral() {
        WorkflowContext context = newContext(Map.of());
        context.putVariable("num", 42);
        context.putVariable("flag", true);
        assertEquals("42", context.render("{{num}}"));
        assertEquals("true", context.render("{{flag}}"));
    }

    // ==================== 循环作用域（spec: Loop scope variables） ====================

    @Test
    void loopScopeVariables() {
        // 子上下文注入 item/index/iteration；父上下文不可见
        WorkflowContext parent = newContext(Map.of());
        Map<String, Object> loopVars = new LinkedHashMap<>();
        loopVars.put("item", "element-0");
        loopVars.put("index", 0);
        loopVars.put("iteration", 1);
        WorkflowContext child = new WorkflowContext(parent.getInstance(), loopVars, objectMapper, parent);
        child.putAllVariables(loopVars);

        assertEquals("element-0", child.render("{{item}}"));
        assertEquals("0", child.render("{{index}}"));
        // 父上下文没有循环变量
        assertEquals("{{item}}", parent.render("{{item}}"));
        // 子上下文可读父变量（穿透）
        parent.putVariable("upstream", "父级输出");
        assertEquals("父级输出", child.render("{{upstream}}"));
    }

    // ==================== 系统变量（spec: System variables） ====================

    @Test
    void systemVariables() {
        WorkflowContext context = newContext(Map.of());
        context.putVariable("sys.instanceId", 100L);
        context.putVariable("sys.userId", 1L);
        context.putVariable("sys.username", "admin");
        context.putVariable("sys.triggerType", "MANUAL");
        assertEquals("实例 100 用户 1 admin MANUAL",
                context.render("实例 {{sys.instanceId}} 用户 {{sys.userId}} {{sys.username}} {{sys.triggerType}}"));
    }

    // ==================== 会话变量（spec: Conversation variables in agent workflow mode） ====================

    @Test
    void conversationVariables() {
        WorkflowContext context = newContext(Map.of());
        // 会话变量按嵌套结构注入：conv → {inputs: {topic: 周报}}
        Map<String, Object> inputs = new LinkedHashMap<>();
        inputs.put("topic", "周报");
        Map<String, Object> conv = new LinkedHashMap<>();
        conv.put("inputs", inputs);
        context.putVariable("conv", conv);
        assertEquals("周报", context.render("{{conv.inputs.topic}}"));
    }

    // ==================== 旧写法 a.b.c 嵌套下钻 ====================

    @Test
    void legacyNestedPath() {
        WorkflowContext context = newContext(Map.of());
        context.putVariable("obj", Map.of("a", Map.of("b", Map.of("c", "deep"))));
        assertEquals("deep", context.render("{{obj.a.b.c}}"));
    }

    // ==================== getVariable 直接取值 ====================

    @Test
    void getVariablePath() {
        WorkflowContext context = newContext(Map.of());
        // 模拟 start 节点：入参进入变量池后按嵌套路径取值
        context.putVariable("x", Map.of("y", 7));
        assertEquals(7, context.getVariable("x.y"));
        assertNull(context.getVariable("x.z"));
    }

    // ==================== setNodeOutput 三处写入（D3） ====================

    @Test
    void setNodeOutputWritesThreePlaces() {
        WorkflowContext context = newContext(Map.of());
        GraphNode node = node("n1", "alias");
        context.setNodeOutput(node, "值");
        // nodeOutputs + variables[nodeId] + variables[alias]
        assertEquals("值", context.getNodeOutputs().get("n1"));
        assertEquals("值", context.getVariables().get("n1"));
        assertEquals("值", context.getVariables().get("alias"));
    }

    // ==================== 子上下文写入不泄漏父级 ====================

    @Test
    void childWritesDoNotLeakToParent() {
        WorkflowContext parent = newContext(Map.of());
        WorkflowContext child = new WorkflowContext(parent.getInstance(), Map.of(), objectMapper, parent);
        child.putVariable("child_only", "x");
        assertNull(parent.getVariable("child_only"));
    }
}
