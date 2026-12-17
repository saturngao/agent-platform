package com.aip.platform.workflow;

import com.aip.platform.llm.client.LlmResponse;
import com.aip.platform.workflow.dto.GraphDef;
import com.aip.platform.workflow.dto.GraphEdge;
import com.aip.platform.workflow.dto.GraphNode;
import com.aip.platform.workflow.engine.GraphSchedulerRegistry;
import com.aip.platform.workflow.engine.WorkflowEngine;
import com.aip.platform.workflow.engine.WorkflowEventBus;
import com.aip.platform.workflow.engine.executor.ConditionExecutor;
import com.aip.platform.workflow.engine.executor.EndExecutor;
import com.aip.platform.workflow.engine.executor.LlmExecutor;
import com.aip.platform.workflow.engine.executor.StartExecutor;
import com.aip.platform.workflow.entity.WfDefinition;
import com.aip.platform.workflow.entity.WfInstance;
import com.aip.platform.workflow.entity.WfNodeRun;
import com.aip.platform.workflow.mapper.WfDefinitionMapper;
import com.aip.platform.workflow.mapper.WfInstanceMapper;
import com.aip.platform.workflow.mapper.WfNodeRunMapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 任务 12.1 验收：旧画布金标准回归。
 *
 * <p>背景：仓库无 git 历史、无旧引擎可执行分支，无法「升级前录制」，
 * 因此按变更前旧引擎的<b>单链路语义</b>手工编码期望的 {@code wf_node_run}
 * 序列（node_id 按 seq_no 升序 + status + 关键 output_data），
 * 在 H2 基座上用真实执行器（Start/Llm/Condition/End + LLM 桩）跑同一入参，
 * 断言执行序列与升级前一致。</p>
 *
 * <p>覆盖 6 类旧画布：sql/schema.sql 示例工作流（显式 target 路由 + defaultTarget）、
 * 线性链、条件 branch_N 出口路由、条件未命中走 defaultTarget、菱形并行汇合、
 * 条件未命中且无 defaultTarget 自然结束。</p>
 *
 * <p>说明：升级前旧引擎不会为未走到的后继写 SKIPPED 记录（新调度器补充了这一标注），
 * 金标准断言只针对执行节点序列；SKIPPED 行作为新行为单独断言，不参与金标准比较。</p>
 */
class OldCanvasGoldenRegressionTest extends LowcodeH2Base {

    private final ObjectMapper mapper = new ObjectMapper();
    private final RecordingLlmTestClient llmClient = new RecordingLlmTestClient();

    // ==================== 基座工具 ====================

    private WorkflowEngine engine() {
        return new WorkflowEngine(mapper,
                List.of(new StartExecutor(), new EndExecutor(),
                        new ConditionExecutor(mapper),
                        new LlmExecutor(llmClient, null, mapper)),
                session.getMapper(WfInstanceMapper.class),
                session.getMapper(WfNodeRunMapper.class),
                Runnable::run,
                new GraphSchedulerRegistry(),
                new WorkflowEventBus(),
                0L, 0, 1000L);
    }

    /** 落库定义 → 同步执行 → 断言实例 SUCCESS，返回该实例的 wf_node_run（按 seq_no 升序） */
    private List<WfNodeRun> runGolden(String defCode, String graphJson, Map<String, Object> params,
                                      String llmContent) {
        llmClient.response = LlmResponse.ok(llmContent);
        WfDefinition def = new WfDefinition();
        def.setDefCode(defCode);
        def.setDefName(defCode);
        def.setGraphJson(graphJson);
        def.setVersion(1);
        def.setStatus(1);
        def.setPublished(1);
        def.setPublishedVersion(1);
        def.setDeptId(1L);
        session.getMapper(WfDefinitionMapper.class).insert(def);

        WfInstance instance = engine().run(def, params, WfInstance.TRIGGER_MANUAL);
        assertEquals(WfInstance.STATUS_SUCCESS, instance.getStatus(),
                "金标准用例应全部执行成功，实际：" + instance.getStatus());
        return session.getMapper(WfNodeRunMapper.class).selectList(
                new LambdaQueryWrapper<WfNodeRun>()
                        .eq(WfNodeRun::getInstanceId, instance.getInstanceId())
                        .orderByAsc(WfNodeRun::getSeqNo));
    }

    /** 金标准序列：按 seq_no 升序的执行节点 id 列表（仅 SUCCESS） */
    private static List<String> successOrder(List<WfNodeRun> runs) {
        return runs.stream()
                .filter(r -> WfNodeRun.STATUS_SUCCESS.equals(r.getStatus()))
                .map(WfNodeRun::getNodeId)
                .collect(Collectors.toList());
    }

    /** 未走到节点集合（新调度器补充的 SKIPPED 标注，不计入金标准） */
    private static Set<String> skippedNodes(List<WfNodeRun> runs) {
        return runs.stream()
                .filter(r -> WfNodeRun.STATUS_SKIPPED.equals(r.getStatus()))
                .map(WfNodeRun::getNodeId)
                .collect(Collectors.toCollection(TreeSet::new));
    }

    private static int seqOf(List<WfNodeRun> runs, String nodeId) {
        return runs.stream()
                .filter(r -> nodeId.equals(r.getNodeId()))
                .map(WfNodeRun::getSeqNo)
                .findFirst().orElseThrow(() -> new AssertionError("节点不存在：" + nodeId));
    }

    private static GraphNode node(String id, String type, Object... keyValue) {
        GraphNode node = new GraphNode();
        node.setId(id);
        node.setType(type);
        node.setName(id);
        Map<String, Object> data = new HashMap<>();
        for (int i = 0; i + 1 < keyValue.length; i += 2) {
            data.put(String.valueOf(keyValue[i]), keyValue[i + 1]);
        }
        node.setData(data);
        return node;
    }

    private static GraphEdge edge(String source, String target) {
        GraphEdge edge = new GraphEdge();
        edge.setId(source + "-" + target);
        edge.setSource(source);
        edge.setTarget(target);
        return edge;
    }

    private static GraphEdge handleEdge(String source, String target, String handle) {
        GraphEdge edge = edge(source, target);
        edge.setSourceHandle(handle);
        return edge;
    }

    private static GraphDef graph(List<GraphNode> nodes, List<GraphEdge> edges) {
        GraphDef def = new GraphDef();
        def.setNodes(nodes);
        def.setEdges(edges);
        return def;
    }

    /** 旧画布条件节点 branches（Map 列表，与设计器保存格式一致） */
    private static List<Map<String, Object>> branches(Object... rows) {
        List<Map<String, Object>> list = new java.util.ArrayList<>();
        for (int i = 0; i < rows.length; i++) {
            @SuppressWarnings("unchecked")
            Map<String, Object> row = (Map<String, Object>) rows[i];
            list.add(row);
        }
        return list;
    }

    private static Map<String, Object> branch(String condition, String target, String label) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("condition", condition);
        row.put("target", target);
        row.put("label", label);
        return row;
    }

    private String toJson(GraphDef def) {
        try {
            return mapper.writeValueAsString(def);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    // ==================== 用例 1：schema.sql 示例工作流 ====================

    /**
     * sql/schema.sql:742 的演示工作流「周报自动摘要流程」（weekly_digest），
     * JSON 为原文（引号转义 \u0027 按语义归一为 ''）。
     * 旧引擎期望序列：start → n_llm → n_cond → n_end_ok（有内容分支命中，target 显式路由）。
     */
    private static final String DEMO_GRAPH_JSON = """
            {"nodes":[
              {"id":"start","type":"start","name":"开始","data":{"outputs":["rawText"]}},
              {"id":"n_llm","type":"llm","name":"生成摘要","data":{"modelId":null,"modelCode":"","systemPrompt":"你是一名善于提炼重点的项目管理助理，输出简洁的中文报告。","userPrompt":"请把以下工作日志整理为一份周报，包含【本周概览】【关键进展】【风险阻塞】【下周计划】四个小节：\\n{{rawText}}","temperature":0.4,"maxTokens":1500,"outputVar":"summaryMd"}},
              {"id":"n_cond","type":"condition","name":"摘要是否为空","data":{"branches":[{"condition":"{{summaryMd}} != null && {{summaryMd}} != ''","target":"n_end_ok","label":"有内容"},{"condition":"true","target":"n_end_fail","label":"为空"}],"defaultTarget":"n_end_fail"}},
              {"id":"n_end_ok","type":"end","name":"输出结果","data":{"outputTemplate":"{{summaryMd}}"}},
              {"id":"n_end_fail","type":"end","name":"摘要失败","data":{"outputTemplate":"摘要生成失败"}}],
             "edges":[
              {"id":"e1","source":"start","target":"n_llm"},
              {"id":"e2","source":"n_llm","target":"n_cond"},
              {"id":"e3","source":"n_cond","target":"n_end_ok","sourceHandle":"有内容"},
              {"id":"e4","source":"n_cond","target":"n_end_fail","sourceHandle":"为空"}]}
            """;

    @Test
    void schemaSqlDemoWorkflowMatchesGoldenSequence() throws Exception {
        List<WfNodeRun> runs = runGolden("weekly_digest", DEMO_GRAPH_JSON,
                Map.of("rawText", "周一完成登录模块；周二修复分页缺陷；周三联调支付。"),
                "## 本周周报：登录模块完成，支付联调中");

        // 金标准（旧引擎单链路语义）：4 个执行节点按序
        assertEquals(List.of("start", "n_llm", "n_cond", "n_end_ok"), successOrder(runs));
        // 未走到的「为空」分支节点被新调度器标注 SKIPPED（新行为，不计金标准）
        assertEquals(Set.of("n_end_fail"), skippedNodes(runs));
        // 结束节点输出 = 摘要内容（outputTemplate {{summaryMd}} 渲染；String 输出原文直存）
        String endOutput = runs.stream()
                .filter(r -> "n_end_ok".equals(r.getNodeId()))
                .map(WfNodeRun::getOutputData).findFirst().orElse(null);
        assertEquals("## 本周周报：登录模块完成，支付联调中", endOutput);
        // 条件节点输出记录命中分支
        String condOutput = runs.stream()
                .filter(r -> "n_cond".equals(r.getNodeId()))
                .map(WfNodeRun::getOutputData).findFirst().orElse(null);
        assertTrue(condOutput.contains("有内容") && condOutput.contains("n_end_ok"),
                "条件节点输出应记录命中分支：" + condOutput);
    }

    // ==================== 用例 2：线性链 ====================

    @Test
    void linearChainOldCanvasMatchesGoldenSequence() {
        GraphDef def = graph(
                List.of(
                        node("start", "start", "outputs", List.of("text")),
                        node("n_llm", "llm", "userPrompt", "润色：{{text}}", "outputVar", "polished"),
                        node("n_end", "end", "outputTemplate", "{{polished}}")),
                List.of(edge("start", "n_llm"), edge("n_llm", "n_end")));

        List<WfNodeRun> runs = runGolden("legacy_linear", toJson(def),
                Map.of("text", "旧画布线性链"), "润色后的旧画布线性链");

        assertEquals(List.of("start", "n_llm", "n_end"), successOrder(runs));
        assertEquals(Set.of(), skippedNodes(runs));
    }

    // ==================== 用例 3：条件 branch_N 出口路由（无显式 target） ====================

    @Test
    void conditionBranchHandleRoutingMatchesGoldenSequence() {
        // 旧画布：branches 不写 target，由连线的 branch_N 出口决定走向
        GraphDef def = graph(
                List.of(
                        node("start", "start", "outputs", List.of("flag")),
                        node("cond", "condition",
                                "branches", branches(
                                        branch("{{flag}} == 'stop'", null, "停止"),
                                        branch("{{flag}} == 'go'", null, "继续")),
                                "defaultTarget", ""),
                        node("a", "llm", "userPrompt", "A 分支：{{flag}}", "outputVar", "outA"),
                        node("b", "llm", "userPrompt", "B 分支：{{flag}}", "outputVar", "outB"),
                        node("n_end", "end", "outputTemplate", "done")),
                List.of(
                        edge("start", "cond"),
                        handleEdge("cond", "a", "branch_0"),
                        handleEdge("cond", "b", "branch_1"),
                        edge("a", "n_end"), edge("b", "n_end")));

        List<WfNodeRun> runs = runGolden("legacy_branch_handle", toJson(def),
                Map.of("flag", "go"), "B 分支结果");

        // 命第二条分支 branch_1 → b 执行，a 未走到
        assertEquals(List.of("start", "cond", "b", "n_end"), successOrder(runs));
        assertEquals(Set.of("a"), skippedNodes(runs));
    }

    // ==================== 用例 4：条件未命中走 defaultTarget ====================

    @Test
    void conditionMissGoesToDefaultTarget() {
        GraphDef def = graph(
                List.of(
                        node("start", "start", "outputs", List.of("score")),
                        node("cond", "condition",
                                "branches", branches(
                                        branch("{{score}} > 100", "high", "高分"),
                                        branch("{{score}} < 0", "neg", "负分")),
                                "defaultTarget", "mid"),
                        node("high", "llm", "userPrompt", "高：{{score}}", "outputVar", "o1"),
                        node("neg", "llm", "userPrompt", "负：{{score}}", "outputVar", "o2"),
                        node("mid", "llm", "userPrompt", "中：{{score}}", "outputVar", "o3"),
                        node("n_end", "end", "outputTemplate", "ranked")),
                List.of(
                        edge("start", "cond"),
                        edge("cond", "high"), edge("cond", "neg"), edge("cond", "mid"),
                        edge("high", "n_end"), edge("neg", "n_end"), edge("mid", "n_end")));

        List<WfNodeRun> runs = runGolden("legacy_default_target", toJson(def),
                Map.of("score", 1), "中档结果");

        // 两个分支均未命中（1 不大于 100 也不小于 0）→ defaultTarget mid
        assertEquals(List.of("start", "cond", "mid", "n_end"), successOrder(runs));
        assertEquals(Set.of("high", "neg"), skippedNodes(runs));
    }

    // ==================== 用例 5：菱形并行汇合 ====================

    @Test
    void diamondTopologyMatchesGoldenNodeSet() {
        GraphDef def = graph(
                List.of(
                        node("start", "start", "outputs", List.of("topic")),
                        node("b", "llm", "userPrompt", "主任务：{{topic}}", "outputVar", "vb"),
                        node("c", "llm", "userPrompt", "支线一：{{vb}}", "outputVar", "vc"),
                        node("d", "llm", "userPrompt", "支线二：{{vb}}", "outputVar", "vd"),
                        node("n_end", "end", "outputTemplate", "merged")),
                List.of(
                        edge("start", "b"),
                        edge("b", "c"), edge("b", "d"),
                        edge("c", "n_end"), edge("d", "n_end")));

        List<WfNodeRun> runs = runGolden("legacy_diamond", toJson(def),
                Map.of("topic", "季度报表"), "菱形输出");

        // 并行分支 c/d 的先后次序在旧引擎即不保证，金标准断言节点集合与拓扑约束：
        // 5 个节点各执行恰好一次，start 先于 b，b 先于 c/d，汇合 n_end 最后且只执行一次
        // 5 个节点各执行恰好一次（集合等值 + 总数 5 ⇒ 无重复执行）
        assertEquals(Set.of("start", "b", "c", "d", "n_end"), Set.copyOf(successOrder(runs)));
        assertEquals(5, successOrder(runs).size());
        assertEquals(1, successOrder(runs).stream().filter("n_end"::equals).count());
        assertTrue(seqOf(runs, "start") < seqOf(runs, "b"));
        assertTrue(seqOf(runs, "b") < seqOf(runs, "c"));
        assertTrue(seqOf(runs, "b") < seqOf(runs, "d"));
        assertTrue(seqOf(runs, "c") < seqOf(runs, "n_end"));
        assertTrue(seqOf(runs, "d") < seqOf(runs, "n_end"));
        assertEquals(Set.of(), skippedNodes(runs));
    }

    // ==================== 用例 6：条件未命中且无 defaultTarget 自然结束 ====================

    @Test
    void conditionMissWithoutDefaultEndsFlow() {
        GraphDef def = graph(
                List.of(
                        node("start", "start", "outputs", List.of("level")),
                        node("cond", "condition",
                                "branches", branches(
                                        branch("{{level}} == 'vip'", "vip", "会员"),
                                        branch("{{level}} == 'svip'", "svip", "超级会员")),
                                "defaultTarget", ""),
                        node("vip", "llm", "userPrompt", "VIP：{{level}}", "outputVar", "ov"),
                        node("svip", "llm", "userPrompt", "SVIP：{{level}}", "outputVar", "os"),
                        node("n_end", "end", "outputTemplate", "classified")),
                List.of(
                        edge("start", "cond"),
                        edge("cond", "vip"), edge("cond", "svip"),
                        edge("vip", "n_end"), edge("svip", "n_end")));

        List<WfNodeRun> runs = runGolden("legacy_no_default", toJson(def),
                Map.of("level", "free"), "不应执行");

        // 旧引擎语义：全不命中且无 defaultTarget → 流程在该节点后自然结束（实例仍 SUCCESS）
        assertEquals(List.of("start", "cond"), successOrder(runs));
        assertEquals(Set.of("vip", "svip", "n_end"), skippedNodes(runs));
    }
}
