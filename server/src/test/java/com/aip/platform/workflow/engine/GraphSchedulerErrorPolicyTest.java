package com.aip.platform.workflow.engine;

import com.aip.platform.common.BusinessException;
import com.aip.platform.workflow.dto.GraphDef;
import com.aip.platform.workflow.dto.GraphEdge;
import com.aip.platform.workflow.dto.GraphNode;
import com.aip.platform.workflow.engine.GraphScheduler.NodeRunSink;
import com.aip.platform.workflow.entity.WfNodeRun;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * 任务 2.4 验收：节点错误处理策略 fail / skip / fallbackValue
 */
class GraphSchedulerErrorPolicyTest {

    static class MemorySink implements NodeRunSink {
        final List<WfNodeRun> runs = new java.util.concurrent.CopyOnWriteArrayList<>();

        @Override
        public void insert(WfNodeRun run) {
            runs.add(run);
        }

        @Override
        public void update(WfNodeRun run) {
        }
    }

    static GraphNode node(String id, String type, Map<String, Object> data) {
        GraphNode node = new GraphNode();
        node.setId(id);
        node.setType(type);
        node.setName(id);
        if (data != null) {
            node.setData(data);
        }
        return node;
    }

    static GraphEdge edge(String source, String target) {
        GraphEdge edge = new GraphEdge();
        edge.setId(source + "-" + target);
        edge.setSource(source);
        edge.setTarget(target);
        return edge;
    }

    /** 失败执行器：指定节点抛异常 */
    static class FailingExecutor implements NodeExecutor {
        final String type;
        final List<String> executed = new java.util.concurrent.CopyOnWriteArrayList<>();
        final Map<String, Runnable> hooks = new java.util.concurrent.ConcurrentHashMap<>();

        FailingExecutor(String type) {
            this.type = type;
        }

        @Override
        public String getType() {
            return type;
        }

        @Override
        public void execute(GraphNode node, WorkflowContext context) {
            executed.add(node.getId());
            Runnable hook = hooks.get(node.getId());
            if (hook != null) {
                hook.run();
            }
            context.setNodeOutput(node.getId(), node.getId() + "_out");
        }
    }

    private final Executor direct = Runnable::run;

    private WorkflowContext runGraph(GraphDef def, FailingExecutor executor, MemorySink sink) throws Exception {
        GraphScheduler scheduler = new GraphScheduler(def, 1L, direct, type -> executor, sink, null, null);
        WorkflowContext context = new WorkflowContext(null, Map.of(), null);
        scheduler.run(context);
        return context;
    }

    private GraphDef linear(Map<String, Object> badNodeData) {
        GraphDef def = new GraphDef();
        def.setNodes(List.of(
                node("start", "start", null),
                node("bad", "code", badNodeData),
                node("end", "end", null)));
        def.setEdges(List.of(edge("start", "bad"), edge("bad", "end")));
        return def;
    }

    // ==================== fail（默认）：中断流程 ====================

    @Test
    void failPolicyAborts() {
        FailingExecutor executor = new FailingExecutor("code");
        executor.hooks.put("bad", () -> {
            throw new BusinessException("boom");
        });
        MemorySink sink = new MemorySink();

        Exception error = assertThrows(Exception.class, () ->
                runGraph(linear(null), executor, sink));
        // 默认 fail：end 不执行
        assertEquals(2, executor.executed.size()); // start + bad
        // wf_node_run：bad 为 FAILED
        WfNodeRun badRun = sink.runs.stream().filter(r -> "bad".equals(r.getNodeId())).findFirst().orElseThrow();
        assertEquals(WfNodeRun.STATUS_FAILED, badRun.getStatus());
        assertEquals("fail", badRun.getErrorPolicy());
        assertEquals("boom", error.getMessage());
    }

    // ==================== skip：SKIPPED 输出 null，继续 ====================

    @Test
    void skipPolicyContinues() throws Exception {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("errorPolicy", "skip");
        FailingExecutor executor = new FailingExecutor("code");
        executor.hooks.put("bad", () -> {
            throw new BusinessException("boom");
        });
        MemorySink sink = new MemorySink();

        WorkflowContext context = assertDoesNotThrow(() -> runGraph(linear(data), executor, sink));

        // 后续节点继续执行
        assertEquals(3, executor.executed.size()); // start + bad + end
        // wf_node_run：bad 为 SKIPPED，输出 null
        WfNodeRun badRun = sink.runs.stream().filter(r -> "bad".equals(r.getNodeId())).findFirst().orElseThrow();
        assertEquals(WfNodeRun.STATUS_SKIPPED, badRun.getStatus());
        assertEquals("skip", badRun.getErrorPolicy());
        // 输出值为 null（下游引用 {{bad}} 得 null）
        assertNull(context.getVariable("bad"));
    }

    // ==================== fallbackValue：SUCCESS 输出默认值，继续 ====================

    @Test
    void fallbackValuePolicyContinues() throws Exception {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("errorPolicy", "fallbackValue");
        data.put("fallbackValue", "N/A");
        FailingExecutor executor = new FailingExecutor("code");
        executor.hooks.put("bad", () -> {
            throw new BusinessException("boom");
        });
        MemorySink sink = new MemorySink();

        WorkflowContext context = assertDoesNotThrow(() -> runGraph(linear(data), executor, sink));

        // 后续节点继续执行
        assertEquals(3, executor.executed.size());
        // wf_node_run：bad 为 SUCCESS，输出 N/A
        WfNodeRun badRun = sink.runs.stream().filter(r -> "bad".equals(r.getNodeId())).findFirst().orElseThrow();
        assertEquals(WfNodeRun.STATUS_SUCCESS, badRun.getStatus());
        assertEquals("N/A", badRun.getOutputData());
        assertEquals("fallbackValue", badRun.getErrorPolicy());
        // 输出值可被下游引用
        assertEquals("N/A", context.getVariable("bad"));
    }

    // ==================== 实例状态语义：skip 后流程成功完成 ====================

    @Test
    void skipPolicyKeepsInstanceRunning() throws Exception {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("errorPolicy", "skip");
        FailingExecutor executor = new FailingExecutor("code");
        executor.hooks.put("bad", () -> {
            throw new BusinessException("boom");
        });
        MemorySink sink = new MemorySink();

        WorkflowContext context = runGraph(linear(data), executor, sink);

        // 跳过不视为实例失败：run() 正常返回（无异常抛出），end 执行
        assertEquals("end_out", context.getNodeOutputs().get("end"));
    }
}
