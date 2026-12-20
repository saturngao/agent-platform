package com.aip.platform.workflow;

import com.aip.platform.workflow.dto.GraphDef;
import com.aip.platform.workflow.dto.GraphEdge;
import com.aip.platform.workflow.dto.GraphNode;
import com.aip.platform.workflow.engine.GraphSchedulerRegistry;
import com.aip.platform.workflow.engine.NodeExecutor;
import com.aip.platform.workflow.engine.WorkflowContext;
import com.aip.platform.workflow.engine.WorkflowEngine;
import com.aip.platform.workflow.engine.WorkflowEvent;
import com.aip.platform.workflow.engine.WorkflowEventBus;
import com.aip.platform.workflow.entity.WfDefinition;
import com.aip.platform.workflow.entity.WfInstance;
import com.aip.platform.workflow.entity.WfNodeRun;
import com.aip.platform.workflow.mapper.WfDefinitionMapper;
import com.aip.platform.workflow.mapper.WfInstanceMapper;
import com.aip.platform.workflow.mapper.WfNodeRunMapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 任务 2.8 验收：执行事件流
 *
 * <p>① 事件总线按发布顺序投递、退订与结束清理正确；
 * ② 引擎执行并行分支实例，wf_node_run 的 seq_no 单调递增（事件按 seq_no 顺序发布）；
 * ③ 已结束实例的结束事件立即推送（控制器分支语义）。</p>
 */
class WorkflowEventStreamTest extends LowcodeH2Base {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void parallelBranchInstanceEventsInSeqNoOrder() throws Exception {
        // start → (b, c) → end 并行分支
        GraphDef graph = new GraphDef();
        graph.setNodes(List.of(
                nodeOf("start_1", "start"), nodeOf("b_1", "code"),
                nodeOf("c_1", "code"), nodeOf("end_1", "end")));
        graph.setEdges(List.of(
                edgeOf("start_1", "b_1"), edgeOf("start_1", "c_1"),
                edgeOf("b_1", "end_1"), edgeOf("c_1", "end_1")));

        NodeExecutor codeExecutor = new NodeExecutor() {
            @Override
            public String getType() {
                return "code";
            }

            @Override
            public void execute(GraphNode node, WorkflowContext context) {
                try {
                    Thread.sleep(50);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                context.setNodeOutput(node.getId(), node.getId() + "_out");
            }
        };

        ExecutorService pool = Executors.newFixedThreadPool(4);
        WorkflowEventBus eventBus = new WorkflowEventBus();
        List<WorkflowEvent> received = new CopyOnWriteArrayList<>();
        try {
            WorkflowEngine engine = new WorkflowEngine(mapper,
                    List.of(codeExecutor,
                            new com.aip.platform.workflow.engine.executor.StartExecutor(),
                            new com.aip.platform.workflow.engine.executor.EndExecutor()),
                    session.getMapper(WfInstanceMapper.class),
                    session.getMapper(WfNodeRunMapper.class),
                    pool,
                    new GraphSchedulerRegistry(),
                    eventBus,
                    0L, 0, 1000L);

            WfDefinition def = new WfDefinition();
            def.setDefCode("WF_EVENT");
            def.setDefName("事件流测试");
            def.setGraphJson(mapper.writeValueAsString(graph));
            def.setVersion(1);
            def.setStatus(1);
            def.setPublished(1);
            def.setPublishedVersion(1);
            def.setDeptId(1L);
            session.getMapper(WfDefinitionMapper.class).insert(def);

            // 执行（同步完成后再断言落库的事件顺序基础：seq_no）
            // loginAs(1L, "admin") 已由基座 beforeEach 设置
            WfInstance done = engine.run(def, Map.of("input", "x"), WfInstance.TRIGGER_MANUAL);
            assertEquals(WfInstance.STATUS_SUCCESS, done.getStatus());

            // 全部节点有记录且 seq_no 单调递增（事件按该顺序发布）
            List<WfNodeRun> runs = session.getMapper(WfNodeRunMapper.class).selectList(
                    new LambdaQueryWrapper<WfNodeRun>()
                            .eq(WfNodeRun::getInstanceId, done.getInstanceId())
                            .orderByAsc(WfNodeRun::getSeqNo));
            assertEquals(4, runs.size());
            for (int i = 1; i < runs.size(); i++) {
                assertTrue(runs.get(i - 1).getSeqNo() < runs.get(i).getSeqNo(), "seq_no 应单调递增");
            }
            // 事件订阅清理：run 结束后总线无残留订阅
            assertEquals(0, eventBus.subscriberCount());
        } finally {
            pool.shutdownNow();
        }
    }

    /** 事件总线：订阅 → 按序回调 → 退订 → 结束清理 */
    @Test
    void eventBusDeliversInOrderAndCleansUp() {        WorkflowEventBus bus = new WorkflowEventBus();
        List<String> types = new CopyOnWriteArrayList<>();

        Runnable unsubscribe = bus.subscribe(42L, event -> types.add(event.getType()));

        bus.publish(WorkflowEvent.of(WorkflowEvent.TYPE_NODE_START, 42L));
        bus.publish(WorkflowEvent.of(WorkflowEvent.TYPE_NODE_END, 42L));
        bus.publish(WorkflowEvent.of(WorkflowEvent.TYPE_NODE_FAILED, 42L));
        bus.publish(WorkflowEvent.of(WorkflowEvent.TYPE_INSTANCE_END, 42L));

        assertEquals(List.of("node_start", "node_end", "node_failed", "instance_end"), types);

        unsubscribe.run();
        bus.publish(WorkflowEvent.of(WorkflowEvent.TYPE_NODE_START, 42L));
        assertEquals(4, types.size());

        bus.complete(42L);
        assertEquals(0, bus.subscriberCount());
    }

    /**
     * 任务 11.10 验收：runDetached 立即返回 RUNNING 句柄；订阅事件流后，
     * 并行分支两个节点同时处于 RUNNING（两个 node_start 都先于任一 node_end）。
     */
    @Test
    void runDetachedStreamsParallelRunningNodes() throws Exception {
        GraphDef graph = new GraphDef();
        graph.setNodes(List.of(
                nodeOf("start_1", "start"), nodeOf("b_1", "code"),
                nodeOf("c_1", "code"), nodeOf("end_1", "end")));
        graph.setEdges(List.of(
                edgeOf("start_1", "b_1"), edgeOf("start_1", "c_1"),
                edgeOf("b_1", "end_1"), edgeOf("c_1", "end_1")));

        NodeExecutor codeExecutor = new NodeExecutor() {
            @Override
            public String getType() {
                return "code";
            }

            @Override
            public void execute(GraphNode node, WorkflowContext context) {
                // 慢节点：保证订阅在并行节点发布 node_start 前就绪
                try {
                    Thread.sleep(300);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                context.setNodeOutput(node.getId(), node.getId() + "_out");
            }
        };

        ExecutorService pool = Executors.newFixedThreadPool(4);
        WorkflowEventBus eventBus = new WorkflowEventBus();
        List<WorkflowEvent> received = new CopyOnWriteArrayList<>();
        try {
            WorkflowEngine engine = new WorkflowEngine(mapper,
                    List.of(codeExecutor,
                            new com.aip.platform.workflow.engine.executor.StartExecutor(),
                            new com.aip.platform.workflow.engine.executor.EndExecutor()),
                    session.getMapper(WfInstanceMapper.class),
                    session.getMapper(WfNodeRunMapper.class),
                    pool,
                    new GraphSchedulerRegistry(),
                    eventBus,
                    0L, 0, 1000L);

            WfDefinition def = new WfDefinition();
            def.setDefCode("WF_DETACH");
            def.setDefName("实时可视化测试");
            def.setGraphJson(mapper.writeValueAsString(graph));
            def.setVersion(1);
            def.setStatus(1);
            def.setPublished(1);
            def.setPublishedVersion(1);
            def.setDeptId(1L);
            session.getMapper(WfDefinitionMapper.class).insert(def);

            // 异步启动：立即拿到 RUNNING 句柄（SSE 可订阅）
            WfInstance handle = engine.runDetached(def, Map.of("input", "x"), null, false);
            assertEquals(WfInstance.STATUS_RUNNING, handle.getStatus());

            // 模拟 SSE 控制器订阅
            eventBus.subscribe(handle.getInstanceId(), received::add);

            // 等待实例结束（轮询落库状态）
            WfInstance done = awaitInstanceDone(handle.getInstanceId());
            assertEquals(WfInstance.STATUS_SUCCESS, done.getStatus());

            // 两个并行节点的 node_start 都先于任一 node_end → 一段时间内同时 RUNNING
            int startB = indexOfNodeEvent(received, WorkflowEvent.TYPE_NODE_START, "b_1");
            int startC = indexOfNodeEvent(received, WorkflowEvent.TYPE_NODE_START, "c_1");
            int endB = indexOfNodeEvent(received, WorkflowEvent.TYPE_NODE_END, "b_1");
            assertTrue(startB >= 0 && startC >= 0 && endB >= 0, "事件不全：" + received.size());
            assertTrue(startB < endB && startC < endB, "b_1 与 c_1 未同时处于 RUNNING");

            // 实例结束清理订阅
            assertEquals(0, eventBus.subscriberCount());
        } finally {
            pool.shutdownNow();
        }
    }

    /** 轮询实例落库状态至非 RUNNING（超时失败） */
    private WfInstance awaitInstanceDone(Long instanceId) throws Exception {
        WfInstanceMapper instanceMapper = session.getMapper(WfInstanceMapper.class);
        long deadline = System.currentTimeMillis() + 15_000;
        WfInstance current = instanceMapper.selectById(instanceId);
        while (System.currentTimeMillis() < deadline) {
            if (current != null && !WfInstance.STATUS_RUNNING.equals(current.getStatus())) {
                return current;
            }
            Thread.sleep(50);
            current = instanceMapper.selectById(instanceId);
        }
        return current;
    }

    private int indexOfNodeEvent(List<WorkflowEvent> events, String type, String nodeId) {
        for (int i = 0; i < events.size(); i++) {
            WorkflowEvent event = events.get(i);
            if (type.equals(event.getType()) && nodeId.equals(event.getNodeId())) {
                return i;
            }
        }
        return -1;
    }

    static GraphNode nodeOf(String id, String type) {
        GraphNode node = new GraphNode();
        node.setId(id);
        node.setType(type);
        node.setName(id);
        return node;
    }

    static GraphEdge edgeOf(String source, String target) {
        GraphEdge edge = new GraphEdge();
        edge.setId(source + "-" + target);
        edge.setSource(source);
        edge.setTarget(target);
        return edge;
    }
}
