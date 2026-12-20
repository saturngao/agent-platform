package com.aip.platform.workflow;

import com.aip.platform.common.BusinessException;
import com.aip.platform.workflow.dto.GraphDef;
import com.aip.platform.workflow.dto.GraphEdge;
import com.aip.platform.workflow.dto.GraphNode;
import com.aip.platform.workflow.engine.GraphSchedulerRegistry;
import com.aip.platform.workflow.engine.NodeExecutor;
import com.aip.platform.workflow.engine.NodeType;
import com.aip.platform.workflow.engine.WorkflowEngine;
import com.aip.platform.workflow.engine.WorkflowEventBus;
import com.aip.platform.workflow.engine.executor.EndExecutor;
import com.aip.platform.workflow.engine.executor.LoopExecutor;
import com.aip.platform.workflow.engine.executor.QuestionExecutor;
import com.aip.platform.workflow.engine.executor.StartExecutor;
import com.aip.platform.workflow.engine.executor.SubflowExecutor;
import com.aip.platform.workflow.engine.executor.VariableExecutor;
import com.aip.platform.workflow.entity.WfDefinition;
import com.aip.platform.workflow.entity.WfInstance;
import com.aip.platform.workflow.entity.WfNodeRun;
import com.aip.platform.workflow.entity.WfQuestion;
import com.aip.platform.workflow.mapper.WfDefinitionMapper;
import com.aip.platform.workflow.mapper.WfDefinitionVersionMapper;
import com.aip.platform.workflow.mapper.WfInstanceMapper;
import com.aip.platform.workflow.mapper.WfNodeRunMapper;
import com.aip.platform.workflow.mapper.WfQuestionMapper;
import com.aip.platform.workflow.service.IWfQuestionService;
import com.aip.platform.workflow.service.impl.WfQuestionServiceImpl;
import com.aip.platform.workflow.snapshot.SnapshotResolver;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.ObjectProvider;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 任务组 4 验收（node-library spec 核心场景）：
 * 4.2 Loop（while / forEach / 空数组 / 最大迭代 / 循环体失败）
 * 4.3 Subflow（成功 / 未发布 / 自引用）
 * 4.5 Variable（assign / aggregate / conv.inputs 会话变量）
 * 4.6 Question（暂停 → 回复 → 继续 / 重复回复拒绝）
 */
class NodeLibraryTest extends LowcodeH2Base {

    private final ObjectMapper mapper = new ObjectMapper();

    private WfInstanceMapper instanceMapper;
    private WfNodeRunMapper nodeRunMapper;
    private WfQuestionMapper questionMapper;
    private GraphSchedulerRegistry registry;
    private WorkflowEngine engine;
    private IWfQuestionService questionService;

    @BeforeEach
    void initEngine() {
        instanceMapper = session.getMapper(WfInstanceMapper.class);
        nodeRunMapper = session.getMapper(WfNodeRunMapper.class);
        questionMapper = session.getMapper(WfQuestionMapper.class);
        registry = new GraphSchedulerRegistry();
        engine = buildEngine(List.of());
        questionService = new WfQuestionServiceImpl(questionMapper, engine);
    }

    /** 子流程执行器走手写 ObjectProvider 桩（返回同一引擎；ObjectProvider 含 JDK 接口 Mockito 无法 mock） */
    private WorkflowEngine buildEngine(List<NodeExecutor> extraExecutors) {
        SnapshotResolver resolver = new SnapshotResolver(
                session.getMapper(WfDefinitionMapper.class),
                session.getMapper(WfDefinitionVersionMapper.class),
                session.getMapper(com.aip.platform.agent.mapper.AgentDefinitionMapper.class),
                session.getMapper(com.aip.platform.agent.mapper.AgentDefinitionVersionMapper.class),
                mapper);
        final WorkflowEngine[] holder = new WorkflowEngine[1];
        ObjectProvider<WorkflowEngine> provider = new ObjectProvider<>() {
            @Override
            public WorkflowEngine getObject() {
                return holder[0];
            }

            @Override
            public WorkflowEngine getObject(Object... args) {
                return holder[0];
            }

            @Override
            public WorkflowEngine getIfAvailable() {
                return holder[0];
            }

            @Override
            public WorkflowEngine getIfUnique() {
                return holder[0];
            }
        };
        List<NodeExecutor> withSubflow = new ArrayList<>(allExecutors(resolver, extraExecutors));
        withSubflow.add(new SubflowExecutor(provider, resolver, instanceMapper, mapper));
        WorkflowEngine subflowEngine = new WorkflowEngine(mapper,
                withSubflow,
                instanceMapper, nodeRunMapper,
                Runnable::run, registry, new WorkflowEventBus(),
                0L, 0, 1000L);
        holder[0] = subflowEngine;
        return subflowEngine;
    }

    private List<NodeExecutor> allExecutors(SnapshotResolver resolver, List<NodeExecutor> extra) {
        // LoopExecutor 需要 executorList（子图注册表）——传全套执行器
        List<NodeExecutor> executors = new ArrayList<>(List.of(
                new StartExecutor(), new EndExecutor(),
                new VariableExecutor(),
                new QuestionExecutor(questionMapper)));
        executors.addAll(extra);
        executors.add(new LoopExecutor(Runnable::run, mapper, executors));
        return executors;
    }

    // ============================ 画布构造 ============================

    private GraphNode node(String id, String type, String name) {
        GraphNode n = new GraphNode();
        n.setId(id);
        n.setType(type);
        n.setName(name);
        return n;
    }

    private GraphNode node(String id, String type, String name, Map<String, Object> data) {
        GraphNode n = node(id, type, name);
        n.setData(data);
        return n;
    }

    private GraphEdge edge(String id, String source, String target) {
        GraphEdge e = new GraphEdge();
        e.setId(id);
        e.setSource(source);
        e.setTarget(target);
        return e;
    }

    private WfDefinition insertDef(String defCode, GraphDef graph) throws Exception {
        WfDefinition def = new WfDefinition();
        def.setDefCode(defCode);
        def.setDefName(defCode);
        def.setGraphJson(mapper.writeValueAsString(graph));
        def.setVersion(0);
        def.setStatus(WfDefinition.STATUS_DRAFT);
        def.setPublished(0);
        def.setDeptId(1L);
        session.getMapper(WfDefinitionMapper.class).insert(def);
        return def;
    }

    /** start→end 直连画布（end 模板） */
    private GraphDef simpleGraph(String endTemplate) {
        GraphDef g = new GraphDef();
        g.setNodes(List.of(node("start_1", "start", "开始"),
                node("end_1", "end", "结束", Map.of("outputTemplate", endTemplate))));
        g.setEdges(List.of(edge("e1", "start_1", "end_1")));
        return g;
    }

    // ============================ 4.2 Loop ============================

    @Test
    void loopForEachRunsBodyPerItem() throws Exception {
        // loop body：start → end（输出模板引用 {{item}}）
        GraphDef body = simpleGraph("item={{item}}");
        Map<String, Object> loopData = Map.of(
                "mode", "forEach",
                "items", "{{list}}",
                "body", body);
        GraphDef graph = new GraphDef();
        graph.setNodes(List.of(
                node("start_1", "start", "开始"),
                node("loop_1", "loop", "循环", loopData),
                node("end_1", "end", "结束", Map.of("outputTemplate", "{{loop_1.output.count}} 项"))));
        graph.setEdges(List.of(
                edge("e1", "start_1", "loop_1"),
                edge("e2", "loop_1", "end_1")));
        WfDefinition def = insertDef("WF_LOOP_FE", graph);

        WfInstance done = engine.run(def, Map.of("list", List.of("a", "b", "c")),
                WfInstance.TRIGGER_MANUAL);
        assertEquals(WfInstance.STATUS_SUCCESS, done.getStatus(), done.getErrorMsg());
        // 输出 count=3（forEach 每项跑一轮 body）
        assertEquals("3 项", textOutput(done));
    }

    @Test
    void loopForEachEmptyArraySkipsBody() throws Exception {
        GraphDef body = simpleGraph("item={{item}}");
        Map<String, Object> loopData = Map.of(
                "mode", "forEach", "items", "{{list}}", "body", body);
        GraphDef graph = new GraphDef();
        graph.setNodes(List.of(
                node("start_1", "start", "开始"),
                node("loop_1", "loop", "循环", loopData),
                node("end_1", "end", "结束", Map.of("outputTemplate", "{{loop_1.output.count}} 项"))));
        graph.setEdges(List.of(
                edge("e1", "start_1", "loop_1"),
                edge("e2", "loop_1", "end_1")));
        WfDefinition def = insertDef("WF_LOOP_EMPTY", graph);

        WfInstance done = engine.run(def, Map.of("list", List.of()),
                WfInstance.TRIGGER_MANUAL);
        assertEquals(WfInstance.STATUS_SUCCESS, done.getStatus());
        assertEquals("0 项", textOutput(done));
    }

    @Test
    void loopWhileExitsWhenBreakConditionHolds() throws Exception {
        // body 输出递增计数（用 VariableExecutor assign 模拟）
        Map<String, Object> bodyCounter = Map.of(
                "operation", "assign",
                "value", "{{iteration}}",
                "target", "counter");
        GraphDef body = new GraphDef();
        body.setNodes(List.of(
                node("start_b", "start", "循环开始"),
                node("var_b", "variable", "计数", bodyCounter),
                node("end_b", "end", "循环结束", Map.of("outputTemplate", "{{counter}}"))));
        body.setEdges(List.of(
                edge("eb1", "start_b", "var_b"),
                edge("eb2", "var_b", "end_b")));

        Map<String, Object> loopData = Map.of(
                "mode", "while",
                "breakCondition", "{{iteration}}",
                "maxIterations", 5,
                "body", body);
        GraphDef graph = new GraphDef();
        graph.setNodes(List.of(
                node("start_1", "start", "开始"),
                node("loop_1", "loop", "循环", loopData),
                node("end_1", "end", "结束", Map.of("outputTemplate", "{{loop_1.output.iterations}} 轮"))));
        graph.setEdges(List.of(
                edge("e1", "start_1", "loop_1"),
                edge("e2", "loop_1", "end_1")));
        WfDefinition def = insertDef("WF_LOOP_WHILE", graph);

        WfInstance done = engine.run(def, Map.of(), WfInstance.TRIGGER_MANUAL);
        assertEquals(WfInstance.STATUS_SUCCESS, done.getStatus(), done.getErrorMsg());
        // 第 1 轮 breakCondition={{iteration}}=0（falsy）继续，第 2 轮=1 成立退出 → iterations=2
        assertEquals("2 轮", textOutput(done));
    }

    @Test
    void loopStopsAtMaxIterations() throws Exception {
        GraphDef body = simpleGraph("x");
        Map<String, Object> loopData = Map.of(
                "mode", "while",
                "breakCondition", "false",
                "maxIterations", 3,
                "body", body);
        GraphDef graph = new GraphDef();
        graph.setNodes(List.of(
                node("start_1", "start", "开始"),
                node("loop_1", "loop", "循环", loopData),
                node("end_1", "end", "结束", Map.of("outputTemplate", "{{loop_1.output.iterations}} 轮"))));
        graph.setEdges(List.of(
                edge("e1", "start_1", "loop_1"),
                edge("e2", "loop_1", "end_1")));
        WfDefinition def = insertDef("WF_LOOP_MAX", graph);

        WfInstance done = engine.run(def, Map.of(), WfInstance.TRIGGER_MANUAL);
        assertEquals(WfInstance.STATUS_SUCCESS, done.getStatus());
        assertEquals("3 轮", textOutput(done));
    }

    @Test
    void loopBodyFailureFailsNode() throws Exception {
        // body 里的 end 输出模板引用不存在的变量不会失败（占位符原样保留）——用非法 body 结构触发失败
        Map<String, Object> loopData = Map.of(
                "mode", "forEach", "items", "{{list}}", "body", "not-a-graph");
        GraphDef graph = new GraphDef();
        graph.setNodes(List.of(
                node("start_1", "start", "开始"),
                node("loop_1", "loop", "循环", loopData),
                node("end_1", "end", "结束", Map.of("outputTemplate", "done"))));
        graph.setEdges(List.of(
                edge("e1", "start_1", "loop_1"),
                edge("e2", "loop_1", "end_1")));
        WfDefinition def = insertDef("WF_LOOP_BAD", graph);

        WfInstance done = engine.run(def, Map.of("list", List.of(1)), WfInstance.TRIGGER_MANUAL);
        assertEquals(WfInstance.STATUS_FAILED, done.getStatus());
        assertTrue(done.getErrorMsg().contains("循环"), done.getErrorMsg());
    }

    // ============================ 4.5 Variable ============================

    @Test
    void variableAssignRendersValue() throws Exception {
        GraphDef graph = new GraphDef();
        graph.setNodes(List.of(
                node("start_1", "start", "开始"),
                node("var_1", "variable", "赋值", Map.of(
                        "operation", "assign",
                        "value", "你好，{{q}}",
                        "target", "greeting")),
                node("end_1", "end", "结束", Map.of("outputTemplate", "{{greeting}}"))));
        graph.setEdges(List.of(
                edge("e1", "start_1", "var_1"),
                edge("e2", "var_1", "end_1")));
        WfDefinition def = insertDef("WF_VAR_ASSIGN", graph);

        WfInstance done = engine.run(def, Map.of("q", "张三"), WfInstance.TRIGGER_MANUAL);
        assertEquals(WfInstance.STATUS_SUCCESS, done.getStatus());
        assertEquals("你好，张三", textOutput(done));
    }

    @Test
    void variableAggregateJoinsLoopOutputs() throws Exception {
        GraphDef body = simpleGraph("item={{item}}");
        Map<String, Object> loopData = Map.of(
                "mode", "forEach", "items", "{{list}}", "body", body);
        GraphDef graph = new GraphDef();
        graph.setNodes(List.of(
                node("start_1", "start", "开始"),
                node("loop_1", "loop", "循环", loopData),
                node("var_1", "variable", "聚合", Map.of(
                        "operation", "aggregate",
                        "source", "{{loop_1.output.items}}",
                        "aggType", "join",
                        "separator", "|",
                        "target", "joined")),
                node("end_1", "end", "结束", Map.of("outputTemplate", "{{joined}}"))));
        graph.setEdges(List.of(
                edge("e1", "start_1", "loop_1"),
                edge("e2", "loop_1", "var_1"),
                edge("e3", "var_1", "end_1")));
        WfDefinition def = insertDef("WF_VAR_AGG", graph);

        WfInstance done = engine.run(def, Map.of("list", List.of("a", "b")), WfInstance.TRIGGER_MANUAL);
        assertEquals(WfInstance.STATUS_SUCCESS, done.getStatus(), done.getErrorMsg());
        assertEquals("item=a|item=b", textOutput(done));
    }

    @Test
    void variableAggregateSumAndCount() throws Exception {
        GraphDef graph = new GraphDef();
        graph.setNodes(List.of(
                node("start_1", "start", "开始"),
                node("var_1", "variable", "求和", Map.of(
                        "operation", "aggregate",
                        "source", "{{list}}",
                        "aggType", "sum",
                        "target", "total")),
                node("end_1", "end", "结束", Map.of("outputTemplate", "sum={{total}}"))));
        graph.setEdges(List.of(
                edge("e1", "start_1", "var_1"),
                edge("e2", "var_1", "end_1")));
        WfDefinition def = insertDef("WF_VAR_SUM", graph);

        WfInstance done = engine.run(def, Map.of("list", List.of(1, 2, 3.5)), WfInstance.TRIGGER_MANUAL);
        assertEquals(WfInstance.STATUS_SUCCESS, done.getStatus());
        assertEquals("sum=6.5", textOutput(done));
    }

    @Test
    void variableWritesConversationInput() throws Exception {
        GraphDef graph = new GraphDef();
        graph.setNodes(List.of(
                node("start_1", "start", "开始"),
                node("var_1", "variable", "会话变量", Map.of(
                        "operation", "assign",
                        "value", "{{q}}",
                        "target", "conv.inputs.topic")),
                node("end_1", "end", "结束", Map.of("outputTemplate", "saved"))));
        graph.setEdges(List.of(
                edge("e1", "start_1", "var_1"),
                edge("e2", "var_1", "end_1")));
        WfDefinition def = insertDef("WF_VAR_CONV", graph);

        WfInstance done = engine.run(def, Map.of("q", "周报"), WfInstance.TRIGGER_MANUAL);
        assertEquals(WfInstance.STATUS_SUCCESS, done.getStatus());
        // 落库的 variables 快照含 conv.inputs.topic（7.5 工作流模式运行时透传）
        assertTrue(done.getVariables().contains("\"topic\":\"周报\""), done.getVariables());
    }

    // ============================ 4.6 Question ============================

    @Test
    void questionPausesAndResumes() throws Exception {
        GraphDef graph = new GraphDef();
        graph.setNodes(List.of(
                node("start_1", "start", "开始"),
                node("ask_1", "question", "人工介入", Map.of(
                        "question", "您希望生成什么主题的{{q}}？")),
                node("end_1", "end", "结束", Map.of("outputTemplate", "主题：{{ask_1.output}}"))));
        graph.setEdges(List.of(
                edge("e1", "start_1", "ask_1"),
                edge("e2", "ask_1", "end_1")));
        WfDefinition def = insertDef("WF_QA", graph);

        // 第一次运行：WAITING 暂停 + PENDING 问题记录
        WfInstance paused = engine.run(def, Map.of("q", "周报"), WfInstance.TRIGGER_MANUAL);
        assertEquals(WfInstance.STATUS_WAITING, paused.getStatus());
        assertEquals(1, count("SELECT COUNT(1) FROM wf_question WHERE status='PENDING'"));
        Long questionId = Long.valueOf(queryValue("SELECT question_id FROM wf_question"));
        assertEquals("您希望生成什么主题的周报？", queryValue("SELECT question FROM wf_question"));
        assertNull(paused.getEndTime());

        // 回复：实例恢复执行至 SUCCESS
        WfInstance resumed = questionService.answer(questionId, "AI 落地实践");
        assertEquals(WfInstance.STATUS_SUCCESS, resumed.getStatus(), resumed.getErrorMsg());
        assertEquals("主题：AI 落地实践", textOutput(resumed));
        assertEquals("ANSWERED", queryValue("SELECT status FROM wf_question"));
        assertEquals("admin", queryValue("SELECT answer_by FROM wf_question"));
        // 调度器已注销
        assertNull(registry.get(resumed.getInstanceId()));
    }

    @Test
    void questionSecondWaitResumesAgain() throws Exception {
        // 两个 question 串联：第一次回复后遇到第二个暂停
        GraphDef graph = new GraphDef();
        graph.setNodes(List.of(
                node("start_1", "start", "开始"),
                node("ask_1", "question", "问题1", Map.of("question", "第一个问题")),
                node("ask_2", "question", "问题2", Map.of("question", "第二个问题")),
                node("end_1", "end", "结束", Map.of(
                        "outputTemplate", "{{ask_1.output}}+{{ask_2.output}}"))));
        graph.setEdges(List.of(
                edge("e1", "start_1", "ask_1"),
                edge("e2", "ask_1", "ask_2"),
                edge("e3", "ask_2", "end_1")));
        WfDefinition def = insertDef("WF_QA2", graph);

        WfInstance first = engine.run(def, Map.of(), WfInstance.TRIGGER_MANUAL);
        assertEquals(WfInstance.STATUS_WAITING, first.getStatus());
        Long q1 = Long.valueOf(queryValue("SELECT question_id FROM wf_question WHERE node_id='ask_1'"));

        WfInstance second = questionService.answer(q1, "一答");
        assertEquals(WfInstance.STATUS_WAITING, second.getStatus());
        Long q2 = Long.valueOf(queryValue("SELECT question_id FROM wf_question WHERE node_id='ask_2' AND status='PENDING'"));

        WfInstance done = questionService.answer(q2, "二答");
        assertEquals(WfInstance.STATUS_SUCCESS, done.getStatus(), done.getErrorMsg());
        assertEquals("一答+二答", textOutput(done));
    }

    @Test
    void questionDuplicateAnswerRejected() throws Exception {
        GraphDef graph = new GraphDef();
        graph.setNodes(List.of(
                node("start_1", "start", "开始"),
                node("ask_1", "question", "人工介入", Map.of("question", "问题")),
                node("end_1", "end", "结束", Map.of("outputTemplate", "{{ask_1.output}}"))));
        graph.setEdges(List.of(
                edge("e1", "start_1", "ask_1"),
                edge("e2", "ask_1", "end_1")));
        WfDefinition def = insertDef("WF_QA_DUP", graph);

        WfInstance paused = engine.run(def, Map.of(), WfInstance.TRIGGER_MANUAL);
        assertEquals(WfInstance.STATUS_WAITING, paused.getStatus());
        Long questionId = Long.valueOf(queryValue("SELECT question_id FROM wf_question"));

        questionService.answer(questionId, "答案");
        // 已回复的问题再次回复 → 业务异常
        BusinessException ex = assertThrows(BusinessException.class,
                () -> questionService.answer(questionId, "重复答案"));
        assertTrue(ex.getMessage().contains("已处理"), ex.getMessage());
    }

    @Test
    void questionUnknownRejected() {
        BusinessException ex = assertThrows(BusinessException.class,
                () -> questionService.answer(999L, "答案"));
        assertTrue(ex.getMessage().contains("不存在"), ex.getMessage());
    }

    // ============================ 4.3 Subflow ============================

    @Test
    void subflowCallsPublishedSnapshot() throws Exception {
        // 目标工作流：发布（快照输出 v1）
        WfDefinition target = insertDef("WF_SUB_TARGET", simpleGraph("目标 v1 输出"));
        publish(target);

        Map<String, Object> subflowData = Map.of(
                "defId", target.getDefId(),
                "params", Map.of("name", "{{who}}"));
        GraphDef graph = new GraphDef();
        graph.setNodes(List.of(
                node("start_1", "start", "开始"),
                node("sub_1", "subflow", "子流程", subflowData),
                node("end_1", "end", "结束", Map.of("outputTemplate", "{{sub_1.output}}"))));
        graph.setEdges(List.of(
                edge("e1", "start_1", "sub_1"),
                edge("e2", "sub_1", "end_1")));
        WfDefinition def = insertDef("WF_SUB_CALLER", graph);

        WfInstance done = engine.run(def, Map.of("who", "张三"), WfInstance.TRIGGER_MANUAL);
        assertEquals(WfInstance.STATUS_SUCCESS, done.getStatus(), done.getErrorMsg());
        assertEquals("目标 v1 输出", textOutput(done));
        // 子实例落库：SUBFLOW 触发 + parent_run_id 关联 + def_version=1
        assertEquals("SUBFLOW", queryValue("SELECT trigger_type FROM wf_instance WHERE parent_run_id="
                + done.getInstanceId()));
        assertEquals(1, count("SELECT COUNT(1) FROM wf_instance WHERE def_version=1 AND trigger_type='SUBFLOW'"));
    }

    @Test
    void subflowUnpublishedTargetFails() throws Exception {
        WfDefinition target = insertDef("WF_SUB_UNPUB", simpleGraph("草稿"));
        Map<String, Object> subflowData = Map.of("defId", target.getDefId(), "params", Map.of());
        GraphDef graph = new GraphDef();
        graph.setNodes(List.of(
                node("start_1", "start", "开始"),
                node("sub_1", "subflow", "子流程", subflowData),
                node("end_1", "end", "结束", Map.of("outputTemplate", "x"))));
        graph.setEdges(List.of(
                edge("e1", "start_1", "sub_1"),
                edge("e2", "sub_1", "end_1")));
        WfDefinition def = insertDef("WF_SUB_UNPUB_CALLER", graph);

        WfInstance done = engine.run(def, Map.of(), WfInstance.TRIGGER_MANUAL);
        assertEquals(WfInstance.STATUS_FAILED, done.getStatus());
        assertTrue(done.getErrorMsg().contains("未发布"), done.getErrorMsg());
    }

    @Test
    void subflowSelfReferenceRejected() throws Exception {
        // 自引用：defId 指向自身（保存时校验 + 运行时兜底）
        GraphDef graph = new GraphDef();
        graph.setNodes(List.of(
                node("start_1", "start", "开始"),
                node("sub_1", "subflow", "子流程", Map.of()),
                node("end_1", "end", "结束", Map.of("outputTemplate", "x"))));
        graph.setEdges(List.of(
                edge("e1", "start_1", "sub_1"),
                edge("e2", "sub_1", "end_1")));
        WfDefinition def = insertDef("WF_SUB_SELF", graph);
        // defId 在运行时才能对比（构造后补写进 graph_json 不便，直接跑——defId 配置缺失报错）
        WfInstance done = engine.run(def, Map.of(), WfInstance.TRIGGER_MANUAL);
        assertEquals(WfInstance.STATUS_FAILED, done.getStatus());
        assertTrue(done.getErrorMsg().contains("defId"), done.getErrorMsg());
    }

    @Test
    void subflowSelfReferenceDefEqualsSelfRejected() throws Exception {
        GraphDef graph = new GraphDef();
        graph.setNodes(List.of(
                node("start_1", "start", "开始"),
                node("end_1", "end", "结束", Map.of("outputTemplate", "x"))));
        graph.setEdges(List.of(edge("e1", "start_1", "end_1")));
        WfDefinition def = insertDef("WF_SUB_SELF2", graph);

        // 画布 subflow defId=自身：插入后再改画布（简化：直接构造带 defId 的图重跑）
        GraphNode subNode = node("sub_1", "subflow", "子流程", Map.of("defId", def.getDefId()));
        GraphDef selfGraph = new GraphDef();
        selfGraph.setNodes(List.of(
                node("start_1", "start", "开始"), subNode,
                node("end_1", "end", "结束", Map.of("outputTemplate", "x"))));
        selfGraph.setEdges(List.of(
                edge("e1", "start_1", "sub_1"),
                edge("e2", "sub_1", "end_1")));
        def.setGraphJson(mapper.writeValueAsString(selfGraph));
        session.getMapper(WfDefinitionMapper.class).updateById(def);

        WfInstance done = engine.run(def, Map.of(), WfInstance.TRIGGER_MANUAL);
        assertEquals(WfInstance.STATUS_FAILED, done.getStatus());
        assertTrue(done.getErrorMsg().contains("自身"), done.getErrorMsg());
    }

    @Test
    void subflowCycleSaveRejected() throws Exception {
        // A → B → A 间接环：保存 B（指向 A）时被拒
        GraphDef plain = new GraphDef();
        plain.setNodes(List.of(node("start_1", "start", "开始"),
                node("end_1", "end", "结束", Map.of("outputTemplate", "x"))));
        plain.setEdges(List.of(edge("e1", "start_1", "end_1")));
        WfDefinition a = insertDef("WF_CYCLE_A", plain);

        // B 画布 subflow → A（无环）；保存成功
        GraphDef bGraph = new GraphDef();
        bGraph.setNodes(List.of(node("start_1", "start", "开始"),
                node("sub_1", "subflow", "子流程", Map.of("defId", a.getDefId())),
                node("end_1", "end", "结束", Map.of("outputTemplate", "x"))));
        bGraph.setEdges(List.of(edge("e1", "start_1", "sub_1"), edge("e2", "sub_1", "end_1")));
        WfDefinition b = insertDef("WF_CYCLE_B", bGraph);

        // A 改画布指向 B（形成 A→B→A 环）→ updateDefinition 拒绝
        GraphDef aCycle = new GraphDef();
        aCycle.setNodes(List.of(node("start_1", "start", "开始"),
                node("sub_1", "subflow", "子流程", Map.of("defId", b.getDefId())),
                node("end_1", "end", "结束", Map.of("outputTemplate", "x"))));
        aCycle.setEdges(List.of(edge("e1", "start_1", "sub_1"), edge("e2", "sub_1", "end_1")));

        SnapshotResolver resolver = new SnapshotResolver(
                session.getMapper(WfDefinitionMapper.class),
                session.getMapper(WfDefinitionVersionMapper.class),
                session.getMapper(com.aip.platform.agent.mapper.AgentDefinitionMapper.class),
                session.getMapper(com.aip.platform.agent.mapper.AgentDefinitionVersionMapper.class),
                mapper);
        com.aip.platform.workflow.service.impl.WfDefinitionServiceImpl service =
                new com.aip.platform.workflow.service.impl.WfDefinitionServiceImpl(
                        mapper, null, null, null, resolver, session.getMapper(WfNodeRunMapper.class));
        try {
            java.lang.reflect.Field bm = com.baomidou.mybatisplus.extension.service.impl.ServiceImpl.class
                    .getDeclaredField("baseMapper");
            bm.setAccessible(true);
            bm.set(service, session.getMapper(WfDefinitionMapper.class));
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }

        WfDefinition edit = new WfDefinition();
        edit.setDefId(a.getDefId());
        edit.setGraphJson(mapper.writeValueAsString(aCycle));
        BusinessException ex = assertThrows(BusinessException.class, () -> service.updateDefinition(edit));
        // 环：A→B→A（B 已存 A 引用，A 再指向 B 即环）
        assertTrue(ex.getMessage().contains("循环引用") || ex.getMessage().contains("自身"), ex.getMessage());
    }

    // ============================ 工具方法 ============================

    /** output_data 语义：JSON 字符串字面量解包为文本（引擎把非 JSON 文本存为字面量） */
    private String textOutput(WfInstance instance) {
        String raw = instance.getOutputData();
        if (raw == null) {
            return null;
        }
        String text = raw.trim();
        // 引擎 buildOutputData：合法 JSON 原样存；非 JSON 文本转 JSON 字符串字面量（含引号与转义）
        try {
            Object parsed = mapper.readValue(text, Object.class);
            if (parsed instanceof String s) {
                return s;
            }
            return text;
        } catch (Exception ignored) {
            return text;
        }
    }

    /** 发布工作流（写 v1 快照 + published_version=1），复用 WfDefinitionServiceImpl 逻辑过重，直接造数据 */
    private void publish(WfDefinition target) {
        exec("INSERT INTO wf_definition_version (def_id, version, graph_json, input_schema, skill_ids_json, publish_by, publish_time, create_time) VALUES ("
                + target.getDefId() + ", 1, '" + target.getGraphJson().replace("'", "''")
                + "', NULL, NULL, 'admin', NOW(), NOW())");
        exec("UPDATE wf_definition SET published_version = 1, published = 1 WHERE def_id = " + target.getDefId());
        target.setPublishedVersion(1);
    }
}
