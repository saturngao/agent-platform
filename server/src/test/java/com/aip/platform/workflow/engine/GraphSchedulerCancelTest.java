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
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 任务 2.6 验收：取消（cancel_flag 语义）——长耗时节点运行中停止，
 * 运行中节点被中断，未开始节点无记录
 */
class GraphSchedulerCancelTest {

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

    @Test
    void stopRunningInstanceInterruptsLongNode() throws Exception {
        // start → slow(长耗时) → end
        GraphDef def = new GraphDef();
        def.setNodes(List.of(
                node("start", "start"), node("slow", "code"), node("end", "end")));
        def.setEdges(List.of(edge("start", "slow"), edge("slow", "end")));

        CountDownLatch slowStarted = new CountDownLatch(1);
        CountDownLatch slowInterrupted = new CountDownLatch(1);

        NodeExecutor executor = new NodeExecutor() {
            @Override
            public String getType() {
                return "code";
            }

            @Override
            public void execute(GraphNode node, WorkflowContext context) {
                if ("slow".equals(node.getId())) {
                    slowStarted.countDown();
                    try {
                        Thread.sleep(30_000); // 长耗时，等待中断
                    } catch (InterruptedException e) {
                        slowInterrupted.countDown();
                        Thread.currentThread().interrupt();
                        throw new RuntimeException("被取消中断", e);
                    }
                }
            }
        };

        MemorySink sink = new MemorySink();
        Executor pool = Executors.newCachedThreadPool();
        GraphScheduler scheduler = new GraphScheduler(def, 1L, pool, type -> executor, sink, null, null);
        WorkflowContext context = new WorkflowContext(null, Map.of(), null);

        // 异步跑调度
        Thread runner = new Thread(() -> {
            try {
                scheduler.run(context);
            } catch (Exception expected) {
                // 取消后失败异常
            }
        });
        runner.start();

        // 等 slow 开始执行
        assertTrue(slowStarted.await(5, TimeUnit.SECONDS));
        // 运行中发起取消
        scheduler.cancel();
        // slow 被中断
        assertTrue(slowInterrupted.await(5, TimeUnit.SECONDS), "运行中节点应被中断");
        runner.join(10_000);

        // 未开始节点无记录：end 没有 wf_node_run
        assertTrue(sink.runs.stream().noneMatch(r -> "end".equals(r.getNodeId())),
                "未开始节点不应有 wf_node_run 记录");
        // 取消后调度器不再提交新节点
        assertFalse(scheduler.isCancelled() == false);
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
}
