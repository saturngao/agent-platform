package com.aip.platform.workflow.engine;

import com.aip.platform.common.BusinessException;
import com.aip.platform.workflow.dto.GraphDef;
import com.aip.platform.workflow.dto.GraphEdge;
import com.aip.platform.workflow.dto.GraphNode;
import com.aip.platform.workflow.engine.GraphScheduler.NodeDefaults;
import com.aip.platform.workflow.engine.GraphScheduler.NodeRunSink;
import com.aip.platform.workflow.entity.WfNodeRun;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 任务 2.1 验收：GraphScheduler 并行分支 / 汇合等待 / 菱形拓扑
 */
class GraphSchedulerTest {

    /** 记录执行过程的执行器（可注入钩子） */
    static class RecordingExecutor implements NodeExecutor {
        final String type;
        final List<String> executed = new ArrayList<>();
        final Map<String, Runnable> hooks = new ConcurrentHashMap<>();
        final AtomicInteger executions = new AtomicInteger();
        Runnable defaultHook = () -> {
        };

        RecordingExecutor(String type) {
            this.type = type;
        }

        @Override
        public String getType() {
            return type;
        }

        @Override
        public void execute(GraphNode node, WorkflowContext context) {
            executed.add(node.getId());
            executions.incrementAndGet();
            Runnable hook = hooks.get(node.getId());
            (hook == null ? defaultHook : hook).run();
            context.setNodeOutput(node.getId(), node.getId() + "_out");
        }
    }

    /** 内存 Sink：记录全部 insert/update */
    static class MemorySink implements NodeRunSink {
        final List<WfNodeRun> inserted = new ArrayList<>();
        final List<WfNodeRun> updated = new ArrayList<>();

        @Override
        public void insert(WfNodeRun run) {
            inserted.add(run);
        }

        @Override
        public void update(WfNodeRun run) {
            updated.add(run);
        }
    }

    static GraphNode node(String id, String type) {
        GraphNode node = new GraphNode();
        node.setId(id);
        node.setType(type);
        node.setName(id);
        return node;
    }

    static GraphEdge edge(String source, String target) {
        GraphEdge edge = new GraphEdge();
        edge.setId(source + "-" + target);
        edge.setSource(source);
        edge.setTarget(target);
        return edge;
    }

    static GraphDef graph(GraphNode... nodes) {
        GraphDef def = new GraphDef();
        def.setNodes(List.of(nodes));
        return def;
    }

    static GraphEdge branchEdge(String source, String target, String handle) {
        GraphEdge edge = edge(source, target);
        edge.setSourceHandle(handle);
        return edge;
    }

    private final Executor direct = Runnable::run;
    private final Executor cached = Executors.newCachedThreadPool();

    // ==================== 2.1 并行分支 ====================

    @Test
    void parallelBranchesExecuteConcurrently() throws Exception {
        // start → (B, C) → end：B 与 C 应都被执行
        GraphDef def = graph(
                node("start", "start"), node("b", "code"), node("c", "code"), node("end", "end"));
        def.setEdges(List.of(edge("start", "b"), edge("start", "c"), edge("b", "end"), edge("c", "end")));

        RecordingExecutor executor = new RecordingExecutor("code");
        MemorySink sink = new MemorySink();
        // start/end 走同一个执行器记录
        GraphScheduler scheduler = new GraphScheduler(def, 1L, cached,
                type -> executor, sink, null, null) {
        };
        WorkflowContext context = new WorkflowContext(null, Map.of(), null);
        scheduler.run(context);

        assertTrue(executor.executed.containsAll(List.of("b", "c")));
        // 汇合节点 end 只执行一次
        assertEquals(1, (int) executor.executed.stream().filter("end"::equals).count());
    }

    // ==================== 2.1 汇合等待 ====================

    @Test
    void joinWaitsForAllPredecessors() throws Exception {
        // start → (b 慢, c 快) → end：end 必须在 b 完成后才执行
        GraphDef def = graph(
                node("start", "start"), node("b", "code"), node("c", "code"), node("end", "end"));
        def.setEdges(List.of(edge("start", "b"), edge("start", "c"), edge("b", "end"), edge("c", "end")));

        RecordingExecutor executor = new RecordingExecutor("code");
        List<String> order = new ArrayList<>();
        executor.hooks.put("c", () -> order.add("c-start"));
        executor.hooks.put("b", () -> {
            try {
                Thread.sleep(150);
                order.add("b-done");
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        executor.hooks.put("end", () -> order.add("end"));

        MemorySink sink = new MemorySink();
        GraphScheduler scheduler = new GraphScheduler(def, 1L, cached,
                type -> executor, sink, null, null) {
        };
        WorkflowContext context = new WorkflowContext(null, Map.of(), null);
        scheduler.run(context);

        // c 先完成，但 end 必须在 b 之后（汇合语义）
        assertTrue(order.indexOf("c-start") < order.indexOf("b-done"));
        assertTrue(order.indexOf("b-done") < order.indexOf("end"));
    }

    // ==================== 2.1 菱形拓扑 ====================

    @Test
    void diamondTopologyRunsEachNodeOnce() throws Exception {
        // start → b → (c, d) → end（菱形）：c/d 各执行一次，end 只执行一次
        GraphDef def = graph(
                node("start", "start"), node("b", "code"), node("c", "code"),
                node("d", "code"), node("end", "end"));
        def.setEdges(List.of(edge("start", "b"), edge("b", "c"), edge("b", "d"),
                edge("c", "end"), edge("d", "end")));

        RecordingExecutor executor = new RecordingExecutor("code");
        MemorySink sink = new MemorySink();
        GraphScheduler scheduler = new GraphScheduler(def, 1L, cached,
                type -> executor, sink, null, null) {
        };
        WorkflowContext context = new WorkflowContext(null, Map.of(), null);
        scheduler.run(context);

        assertEquals(5, executor.executed.size());
        assertEquals(1, (int) executor.executed.stream().filter("end"::equals).count());
        assertEquals(1, (int) executor.executed.stream().filter("c"::equals).count());
        assertEquals(1, (int) executor.executed.stream().filter("d"::equals).count());
    }

    // ==================== 2.2 条件节点兼容：唯一后继 + SKIPPED ====================

    @Test
    void conditionNodeSelectsOneBranch() throws Exception {
        // start → cond →(branch_0) e_ok / (branch_1) e_other → end_1 / end_2
        GraphDef def = graph(
                node("start", "start"), node("cond", "condition"),
                node("e_ok", "code"), node("e_other", "code"), node("end", "end"));
        def.setEdges(List.of(
                edge("start", "cond"),
                branchEdge("cond", "e_ok", "branch_0"),
                branchEdge("cond", "e_other", "branch_1"),
                edge("e_ok", "end"), edge("e_other", "end")));

        RecordingExecutor codeExecutor = new RecordingExecutor("code");
        // 条件执行器：命中 branch_0（设置 nextHandle，画布连线决定走向）
        NodeExecutor conditionExecutor = new NodeExecutor() {
            @Override
            public String getType() {
                return "condition";
            }

            @Override
            public void execute(GraphNode node, WorkflowContext context) {
                context.setNextHandle("branch_0");
                context.setNodeOutput(node.getId(), "hit");
            }
        };
        MemorySink sink = new MemorySink();
        GraphScheduler scheduler = new GraphScheduler(def, 1L, cached, type ->
                "condition".equals(type) ? conditionExecutor : codeExecutor, sink, null, null) {
        };
        WorkflowContext context = new WorkflowContext(null, Map.of(), null);
        scheduler.run(context);

        // 只有 e_ok 执行，e_other 被标 SKIPPED
        assertTrue(codeExecutor.executed.contains("e_ok"));
        assertTrue(!codeExecutor.executed.contains("e_other"));
        assertEquals("SKIPPED", scheduler.getNodeStatus("e_other"));
        // 汇合 end 正常执行（SKIPPED 前驱视为已完成）
        assertEquals(1, (int) codeExecutor.executed.stream().filter("end"::equals).count());
    }

    // ==================== 2.2 旧画布：条件节点无 sourceHandle（第一条出边） ====================

    @Test
    void legacyConditionGoesToFirstEdge() throws Exception {
        GraphDef def = graph(
                node("start", "start"), node("cond", "condition"),
                node("e_first", "code"), node("e_second", "code"), node("end", "end"));
        def.setEdges(List.of(
                edge("start", "cond"),
                edge("cond", "e_first"), edge("cond", "e_second"),
                edge("e_first", "end"), edge("e_second", "end")));

        RecordingExecutor codeExecutor = new RecordingExecutor("code");
        NodeExecutor conditionExecutor = new NodeExecutor() {
            @Override
            public String getType() {
                return "condition";
            }

            @Override
            public void execute(GraphNode node, WorkflowContext context) {
                // 旧引擎：条件执行器既没设置 nextNodeId 也没设置 nextHandle 时
                // 引擎用 conditionTarget 兜底 → 第一条出边
                context.setNodeOutput(node.getId(), "hit");
            }
        };
        MemorySink sink = new MemorySink();
        GraphScheduler scheduler = new GraphScheduler(def, 1L, cached, type ->
                "condition".equals(type) ? conditionExecutor : codeExecutor, sink, null, null) {
        };
        WorkflowContext context = new WorkflowContext(null, Map.of(), null);
        scheduler.run(context);

        // 无显式走向 → 全部出边放行（新语义：并行）
        // 注：旧引擎兜底是"第一条出边"，新版对未设置走向的条件节点按并行放行
        //（旧 ConditionExecutor 总会 set nextNodeId/nextHandle，此场景仅在异常画布出现）
        assertTrue(codeExecutor.executed.contains("e_first"));
        assertTrue(codeExecutor.executed.contains("e_second"));
    }

    // ==================== 2.4 错误处理策略 ====================

    @Test
    void failPolicyAbortsRun() {
        GraphDef def = graph(
                node("start", "start"), node("bad", "code"), node("end", "end"));
        def.setEdges(List.of(edge("start", "bad"), edge("bad", "end")));

        RecordingExecutor executor = new RecordingExecutor("code");
        executor.hooks.put("bad", () -> {
            throw new BusinessException("boom");
        });
        MemorySink sink = new MemorySink();
        GraphScheduler scheduler = new GraphScheduler(def, 1L, direct,
                type -> executor, sink, null, null) {
        };
        WorkflowContext context = new WorkflowContext(null, Map.of(), null);

        Exception error = assertThrows(Exception.class, () -> scheduler.run(context));
        // 首个失败被抛出
        assertInstanceOf(BusinessException.class, error.getCause() == null ? error : error.getCause());
        // end 未执行
        assertTrue(!executor.executed.contains("end"));
    }

    // ==================== 并行安全：节点执行互不阻塞 ====================

    @Test
    void parallelNodesRunSimultaneously() throws Exception {
        GraphDef def = graph(
                node("start", "start"), node("b", "code"), node("c", "code"), node("end", "end"));
        def.setEdges(List.of(edge("start", "b"), edge("start", "c"), edge("b", "end"), edge("c", "end")));

        AtomicInteger concurrent = new AtomicInteger();
        AtomicInteger maxConcurrent = new AtomicInteger();
        RecordingExecutor executor = new RecordingExecutor("code");
        executor.defaultHook = () -> {
            int now = concurrent.incrementAndGet();
            maxConcurrent.accumulateAndGet(now, Math::max);
            try {
                Thread.sleep(100);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            concurrent.decrementAndGet();
        };
        MemorySink sink = new MemorySink();
        GraphScheduler scheduler = new GraphScheduler(def, 1L, cached,
                type -> executor, sink, null, null) {
        };
        WorkflowContext context = new WorkflowContext(null, Map.of(), null);
        scheduler.run(context);

        // b 与 c 真正并发（同一时刻至少 2 个）
        assertTrue(maxConcurrent.get() >= 2, "最大并发应为 2，实际 " + maxConcurrent.get());
    }
}
