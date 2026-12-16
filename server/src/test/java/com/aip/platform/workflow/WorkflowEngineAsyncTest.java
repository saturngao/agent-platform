package com.aip.platform.workflow;

import com.aip.platform.workflow.LowcodeH2Base;
import com.aip.platform.workflow.dto.GraphDef;
import com.aip.platform.workflow.dto.GraphEdge;
import com.aip.platform.workflow.dto.GraphNode;
import com.aip.platform.workflow.engine.GraphSchedulerRegistry;
import com.aip.platform.workflow.engine.NodeExecutor;
import com.aip.platform.workflow.engine.WorkflowContext;
import com.aip.platform.workflow.engine.WorkflowEngine;
import com.aip.platform.workflow.engine.WorkflowEventBus;
import com.aip.platform.workflow.entity.WfDefinition;
import com.aip.platform.workflow.entity.WfInstance;
import com.aip.platform.workflow.mapper.WfDefinitionMapper;
import com.aip.platform.workflow.mapper.WfInstanceMapper;
import com.aip.platform.workflow.mapper.WfNodeRunMapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 任务 2.7 验收：异步执行——runAsync 调用后立即拿到 instanceId，
 * 100ms 内实例已落库且状态为 RUNNING，执行在后台完成
 */
class WorkflowEngineAsyncTest extends LowcodeH2Base {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void asyncRunReturnsImmediatelyWithRunningInstance() throws Exception {
        // 构造 start → slow(150ms) → end 画布
        GraphDef graph = new GraphDef();
        GraphNode start = nodeOf("start_1", "start");
        GraphNode slow = nodeOf("slow_1", "code");
        GraphNode end = nodeOf("end_1", "end");
        graph.setNodes(List.of(start, slow, end));
        graph.setEdges(List.of(edgeOf("start_1", "slow_1"), edgeOf("slow_1", "end_1")));

        CountDownLatch slowExecuting = new CountDownLatch(1);
        NodeExecutor slowCode = new NodeExecutor() {
            @Override
            public String getType() {
                return "code";
            }

            @Override
            public void execute(GraphNode node, WorkflowContext context) {
                if ("slow_1".equals(node.getId())) {
                    slowExecuting.countDown();
                    try {
                        Thread.sleep(150);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                }
                context.setNodeOutput(node.getId(), node.getId() + "_out");
            }
        };

        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            WorkflowEngine engine = new WorkflowEngine(mapper,
                    List.of(slowCode, new com.aip.platform.workflow.engine.executor.StartExecutor(),
                            new com.aip.platform.workflow.engine.executor.EndExecutor()),
                    session.getMapper(WfInstanceMapper.class),
                    session.getMapper(WfNodeRunMapper.class),
                    pool,
                    new GraphSchedulerRegistry(),
                    new WorkflowEventBus(),
                    0L, 0, 1000L);

            // 定义落库（含 graph_json）
            WfDefinition def = new WfDefinition();
            def.setDefCode("WF_ASYNC");
            def.setDefName("异步测试");
            def.setGraphJson(mapper.writeValueAsString(graph));
            def.setVersion(1);
            def.setStatus(1);
            def.setPublished(1);
            def.setPublishedVersion(1);
            def.setDeptId(1L);
            session.getMapper(WfDefinitionMapper.class).insert(def);

            long callStart = System.currentTimeMillis();
            CompletableFuture<WfInstance> future = engine.runAsync(def, Map.of("input", "x"));
            long callCost = System.currentTimeMillis() - callStart;

            // 调用立即返回（后台执行还没完）
            assertTrue(callCost < 100, "runAsync 应立即返回，实际 " + callCost + "ms");
            assertTrue(!future.isDone(), "异步任务在 slow 节点完成前不应结束");

            // 等 slow 开始执行后查库：实例应为 RUNNING
            assertTrue(slowExecuting.await(5, TimeUnit.SECONDS));
            WfInstanceMapper instanceMapper = session.getMapper(WfInstanceMapper.class);
            Long instanceId = null;
            long deadline = System.currentTimeMillis() + 100;
            while (System.currentTimeMillis() < deadline && instanceId == null) {
                List<WfInstance> running = instanceMapper.selectList(
                        new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<WfInstance>()
                                .eq(WfInstance::getStatus, WfInstance.STATUS_RUNNING));
                if (!running.isEmpty()) {
                    instanceId = running.get(0).getInstanceId();
                }
            }
            assertNotNull(instanceId, "100ms 内应能查到 RUNNING 实例");

            // 后台执行完成
            WfInstance done = future.get(10, TimeUnit.SECONDS);
            assertEquals(WfInstance.STATUS_SUCCESS, done.getStatus());
            assertEquals(instanceId, done.getInstanceId());
            // 最终状态落库
            WfInstance loaded = instanceMapper.selectById(instanceId);
            assertEquals(WfInstance.STATUS_SUCCESS, loaded.getStatus());
        } finally {
            pool.shutdownNow();
        }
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
