package com.aip.platform.workflow.engine;

import com.aip.platform.workflow.dto.GraphDef;
import com.aip.platform.workflow.entity.WfNodeRun;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 任务 11.9 验收：GraphScheduler.runFrom
 * 从某节点开始运行（可达子图，范围外级联 SKIPPED）与单节点调试（只执行该节点）。
 */
class GraphSchedulerRunFromTest {

    private final Executor cached = Executors.newCachedThreadPool();

    /** start → b → c → end 线性图 */
    private GraphDef linearGraph() {
        GraphDef def = GraphSchedulerTest.graph(
                GraphSchedulerTest.node("start", "start"),
                GraphSchedulerTest.node("b", "code"),
                GraphSchedulerTest.node("c", "code"),
                GraphSchedulerTest.node("end", "end"));
        def.setEdges(List.of(
                GraphSchedulerTest.edge("start", "b"),
                GraphSchedulerTest.edge("b", "c"),
                GraphSchedulerTest.edge("c", "end")));
        return def;
    }

    @Test
    void singleNodeDebugRunsOnlyThatNode() throws Exception {
        GraphDef def = linearGraph();
        GraphSchedulerTest.RecordingExecutor executor = new GraphSchedulerTest.RecordingExecutor("code");
        GraphSchedulerTest.MemorySink sink = new GraphSchedulerTest.MemorySink();
        GraphScheduler scheduler = new GraphScheduler(def, 1L, cached, type -> executor, sink, null, null);

        WorkflowContext context = new WorkflowContext(null, Map.of(), null);
        scheduler.runFrom("b", true, context);

        assertEquals(1, executor.executed.size());
        assertEquals("b", executor.executed.get(0));
        // 其余节点级联 SKIPPED 并写记录
        assertEquals(3, sink.inserted.stream().filter(r -> WfNodeRun.STATUS_SKIPPED.equals(r.getStatus())).count());
    }

    @Test
    void runFromNodeExecutesReachableSubgraphOnly() throws Exception {
        GraphDef def = linearGraph();
        GraphSchedulerTest.RecordingExecutor executor = new GraphSchedulerTest.RecordingExecutor("code");
        GraphSchedulerTest.MemorySink sink = new GraphSchedulerTest.MemorySink();
        GraphScheduler scheduler = new GraphScheduler(def, 1L, cached, type -> executor, sink, null, null);

        WorkflowContext context = new WorkflowContext(null, Map.of(), null);
        scheduler.runFrom("b", false, context);

        // b 起的可达子图 = b, c, end；start 被跳过
        assertTrue(executor.executed.containsAll(List.of("b", "c", "end")));
        assertFalse(executor.executed.contains("start"));
        assertEquals(1, sink.inserted.stream()
                .filter(r -> WfNodeRun.STATUS_SKIPPED.equals(r.getStatus()) && "start".equals(r.getNodeId())).count());
    }

    @Test
    void singleNodeDebugOutputMatchesFullRun() throws Exception {
        // 全流程运行：b 的输出
        GraphDef full = linearGraph();
        GraphSchedulerTest.RecordingExecutor fullExecutor = new GraphSchedulerTest.RecordingExecutor("code");
        GraphScheduler fullScheduler = new GraphScheduler(full, 1L, cached, type -> fullExecutor,
                new GraphSchedulerTest.MemorySink(), null, null);
        WorkflowContext fullContext = new WorkflowContext(null, Map.of(), null);
        fullScheduler.run(fullContext);
        Object fullBOutput = fullContext.getNodeOutputs().get("b");

        // 单节点调试：同一节点同参数，输出应一致
        GraphDef debug = linearGraph();
        GraphSchedulerTest.RecordingExecutor debugExecutor = new GraphSchedulerTest.RecordingExecutor("code");
        GraphScheduler debugScheduler = new GraphScheduler(debug, 2L, cached, type -> debugExecutor,
                new GraphSchedulerTest.MemorySink(), null, null);
        WorkflowContext debugContext = new WorkflowContext(null, Map.of(), null);
        debugScheduler.runFrom("b", true, debugContext);

        assertEquals(fullBOutput, debugContext.getNodeOutputs().get("b"));
    }

    @Test
    void runFromJoinNodeExecutesItAlone() throws Exception {
        // start → (b, c) → end（end 为汇合）：从 end 开始 = 只执行 end
        GraphDef def = GraphSchedulerTest.graph(
                GraphSchedulerTest.node("start", "start"),
                GraphSchedulerTest.node("b", "code"),
                GraphSchedulerTest.node("c", "code"),
                GraphSchedulerTest.node("end", "end"));
        def.setEdges(List.of(
                GraphSchedulerTest.edge("start", "b"),
                GraphSchedulerTest.edge("start", "c"),
                GraphSchedulerTest.edge("b", "end"),
                GraphSchedulerTest.edge("c", "end")));

        GraphSchedulerTest.RecordingExecutor executor = new GraphSchedulerTest.RecordingExecutor("code");
        GraphScheduler scheduler = new GraphScheduler(def, 1L, cached, type -> executor,
                new GraphSchedulerTest.MemorySink(), null, null);
        WorkflowContext context = new WorkflowContext(null, Map.of(), null);
        scheduler.runFrom("end", false, context);

        assertEquals(List.of("end"), executor.executed);
    }
}
