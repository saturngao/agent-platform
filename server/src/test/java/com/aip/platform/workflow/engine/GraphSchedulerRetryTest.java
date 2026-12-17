package com.aip.platform.workflow.engine;

import com.aip.platform.workflow.dto.GraphDef;
import com.aip.platform.workflow.dto.GraphEdge;
import com.aip.platform.workflow.dto.GraphNode;
import com.aip.platform.workflow.engine.GraphScheduler.NodeRunSink;
import com.aip.platform.workflow.entity.WfNodeRun;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 任务 2.5 验收：节点超时与重试（第一次超时、第二次成功 → retry_count=1、SUCCESS）
 */
class GraphSchedulerRetryTest {

    static class MemorySink implements NodeRunSink {
        final List<WfNodeRun> runs = new CopyOnWriteArrayList<>();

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

    private final Executor direct = Runnable::run;

    @Test
    void retrySucceedsAfterTimeout() throws Exception {
        // bad 节点：第一次睡 500ms（超时 200ms 触发中断），第二次立即成功
        Map<String, Object> badData = new java.util.LinkedHashMap<>();
        badData.put("timeoutMs", 200);
        badData.put("retryCount", 2);
        badData.put("retryIntervalMs", 10);

        GraphDef def = new GraphDef();
        def.setNodes(List.of(
                node("start", "start", null),
                node("bad", "code", badData),
                node("end", "end", null)));
        def.setEdges(List.of(edge("start", "bad"), edge("bad", "end")));

        AtomicInteger attempts = new AtomicInteger();
        NodeExecutor slowThenFast = new NodeExecutor() {
            @Override
            public String getType() {
                return "code";
            }

            @Override
            public void execute(GraphNode node, WorkflowContext context) {
                if (!"bad".equals(node.getId())) {
                    context.setNodeOutput(node.getId(), node.getId() + "_out");
                    return;
                }
                if (attempts.incrementAndGet() == 1) {
                    try {
                        Thread.sleep(500); // 超过 200ms 超时 → 看门狗中断
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        throw new RuntimeException("第一次执行超时被中断", e);
                    }
                }
                context.setNodeOutput(node.getId(), "第" + attempts.get() + "次输出");
            }
        };

        MemorySink sink = new MemorySink();
        GraphScheduler scheduler = new GraphScheduler(def, 1L, direct, type -> slowThenFast, sink, null, null);
        WorkflowContext context = new WorkflowContext(null, Map.of(), null);
        scheduler.run(context);

        // 两次尝试
        assertEquals(2, attempts.get());
        // 最终 SUCCESS
        WfNodeRun badRun = sink.runs.stream().filter(r -> "bad".equals(r.getNodeId())).findFirst().orElseThrow();
        assertEquals(WfNodeRun.STATUS_SUCCESS, badRun.getStatus());
        // retry_count = 1（成功前重试了一次）
        assertEquals(1, badRun.getRetryCount());
        // 后续节点执行
        assertEquals("SUCCESS", scheduler.getNodeStatus("end"));
    }

    @Test
    void allRetriesExhaustedFails() {
        Map<String, Object> badData = new java.util.LinkedHashMap<>();
        badData.put("retryCount", 1);
        badData.put("retryIntervalMs", 0);

        GraphDef def = new GraphDef();
        def.setNodes(List.of(
                node("start", "start", null),
                node("bad", "code", badData),
                node("end", "end", null)));
        def.setEdges(List.of(edge("start", "bad"), edge("bad", "end")));

        AtomicInteger attempts = new AtomicInteger();
        NodeExecutor alwaysFail = new NodeExecutor() {
            @Override
            public String getType() {
                return "code";
            }

            @Override
            public void execute(GraphNode node, WorkflowContext context) {
                if (!"bad".equals(node.getId())) {
                    context.setNodeOutput(node.getId(), node.getId() + "_out");
                    return;
                }
                throw new RuntimeException("始终失败-" + attempts.incrementAndGet());
            }
        };

        MemorySink sink = new MemorySink();
        GraphScheduler scheduler = new GraphScheduler(def, 1L, direct, type -> alwaysFail, sink, null, null);
        WorkflowContext context = new WorkflowContext(null, Map.of(), null);

        try {
            scheduler.run(context);
        } catch (Exception expected) {
            // 预期失败
        }
        // 2 次尝试（1 首次 + 1 重试）
        assertEquals(2, attempts.get());
        WfNodeRun badRun = sink.runs.stream().filter(r -> "bad".equals(r.getNodeId())).findFirst().orElseThrow();
        assertEquals(WfNodeRun.STATUS_FAILED, badRun.getStatus());
        assertEquals(1, badRun.getRetryCount());
        assertEquals("始终失败-2", badRun.getErrorMsg());
        // end 未执行：无 wf_node_run 记录（任务 2.4/2.6 语义：未开始节点无记录）
        assertTrue(sink.runs.stream().noneMatch(r -> "end".equals(r.getNodeId())));
    }
}
