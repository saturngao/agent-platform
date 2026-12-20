package com.aip.platform.workflow.engine;

import cn.hutool.core.util.StrUtil;
import com.aip.platform.common.BusinessException;
import com.aip.platform.common.SecurityUtils;
import com.aip.platform.workflow.dto.GraphDef;
import com.aip.platform.workflow.dto.GraphNode;
import com.aip.platform.workflow.entity.WfDefinition;
import com.aip.platform.workflow.entity.WfInstance;
import com.aip.platform.workflow.entity.WfNodeRun;
import com.aip.platform.workflow.mapper.WfInstanceMapper;
import com.aip.platform.workflow.mapper.WfNodeRunMapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

/**
 * DAG 工作流执行引擎（图调度版）
 *
 * <p>执行流程：解析 graph_json → 校验 → 落库 RUNNING 实例（含 def_version）→
 * GraphScheduler 图调度（入度表 + 就绪队列 + 并行提交）→ 节点记录经 Sink 落
 * wf_node_run → 成功/失败/取消统一回写 wf_instance。</p>
 *
 * <p>调度器语义：并行分支自然并行、汇合等全部前驱、条件节点唯一后继（其余 SKIPPED）、
 * 节点级 fail/skip/fallbackValue 错误策略、超时重试、取消（cancel_flag）。</p>
 *
 * <p>注意：本类不做事务包装。流程执行可能耗时数分钟（等待大模型），
 * 若放在事务里会长时间占用数据库连接；同时失败实例也要落库保留现场，
 * 因此所有异常都在 run() 内部消化，由调用方决定要不要抛。</p>
 */
@Slf4j
@Component
public class WorkflowEngine {

    /** error_msg 为 VARCHAR(2000)，留一点余量 */
    private static final int MAX_ERROR_LENGTH = 1800;

    private final ObjectMapper objectMapper;

    private final WfInstanceMapper instanceMapper;

    private final WfNodeRunMapper nodeRunMapper;

    private final Executor taskExecutor;

    /** 调度器注册表（stop() 经此取消运行中实例） */
    private final GraphSchedulerRegistry schedulerRegistry;

    /** 节点默认配置（platform.workflow.executor.*） */
    private final GraphScheduler.NodeDefaults nodeDefaults;

    /** 执行事件总线（SSE 事件流） */
    private final WorkflowEventBus eventBus;

    /** 节点类型 -> 执行器 */
    private final Map<String, NodeExecutor> executors = new LinkedHashMap<>();

    public WorkflowEngine(ObjectMapper objectMapper,
                          List<NodeExecutor> executorList,
                          WfInstanceMapper instanceMapper,
                          WfNodeRunMapper nodeRunMapper,
                          @Qualifier("taskExecutor") Executor taskExecutor,
                          GraphSchedulerRegistry schedulerRegistry,
                          WorkflowEventBus eventBus,
                          @Value("${platform.workflow.executor.node-timeout-ms:0}") long nodeTimeoutMs,
                          @Value("${platform.workflow.executor.node-retry:0}") int nodeRetry,
                          @Value("${platform.workflow.executor.node-retry-interval-ms:1000}") long nodeRetryIntervalMs) {
        this.objectMapper = objectMapper;
        this.instanceMapper = instanceMapper;
        this.nodeRunMapper = nodeRunMapper;
        this.taskExecutor = taskExecutor;
        this.schedulerRegistry = schedulerRegistry;
        this.eventBus = eventBus;
        this.nodeDefaults = GraphScheduler.NodeDefaults.of(
                nodeTimeoutMs, nodeRetry, nodeRetryIntervalMs, GraphScheduler.POLICY_FAIL);
        if (executorList != null) {
            executorList.forEach(executor -> executors.put(executor.getType(), executor));
        }
        log.info("工作流引擎就绪，已注册节点执行器：{}", executors.keySet());
    }

    // ============================ 对外入口 ============================

    /**
     * 同步执行一次流程
     *
     * @param definition  流程定义（需含 graph_json）
     * @param params      入参
     * @param triggerType 触发方式：MANUAL / API / SCHEDULE / SUBFLOW / AGENT_TOOL
     * @return 执行完成的实例（状态为 SUCCESS / FAILED / STOPPED）
     */
    public WfInstance run(WfDefinition definition, Map<String, Object> params, String triggerType) {
        return run(definition, params, triggerType, SecurityUtils.getUserId(), SecurityUtils.getUsername());
    }

    /**
     * 从指定节点开始执行（11.9 设计器调试：从某节点开始运行 / 单节点调试）
     *
     * @param startNodeId 起始节点 ID（画布节点 id）
     * @param singleNode  true = 只执行该节点；false = 执行其可达子图
     */
    public WfInstance runFrom(WfDefinition definition, Map<String, Object> params,
                              String startNodeId, boolean singleNode) {
        return run(definition, params, WfInstance.TRIGGER_MANUAL, startNodeId, singleNode,
                SecurityUtils.getUserId(), SecurityUtils.getUsername());
    }

    /**
     * 同步执行一次流程（携带业务号，workflow 模式智能体用 {@code agent:convId} 关联实例）
     *
     * @param bizNo 业务号（写入 wf_instance.biz_no，供按会话恢复等待实例）
     */
    public WfInstance run(WfDefinition definition, Map<String, Object> params,
                          String bizNo, String triggerType) {
        WfInstance instance = run(definition, params, triggerType,
                SecurityUtils.getUserId(), SecurityUtils.getUsername());
        WfInstance patch = new WfInstance();
        patch.setInstanceId(instance.getInstanceId());
        patch.setBizNo(bizNo);
        instanceMapper.updateById(patch);
        instance.setBizNo(bizNo);
        return instance;
    }

    /**
     * 异步执行一次流程：实例落库后立即返回，执行在后台进行（2.7）
     *
     * <p>SecurityContext 是线程私有的，异步线程里取不到当前登录人，
     * 因此这里先在调用线程取好 userId / username 再传入。</p>
     */
    public CompletableFuture<WfInstance> runAsync(WfDefinition definition, Map<String, Object> params) {
        Long userId = SecurityUtils.getUserId();
        String username = SecurityUtils.getUsername();
        return CompletableFuture.supplyAsync(
                () -> run(definition, params, WfInstance.TRIGGER_MANUAL, userId, username), taskExecutor);
    }

    // ============================ 核心执行 ============================

    private WfInstance run(WfDefinition definition, Map<String, Object> params, String triggerType,
                           Long userId, String username) {
        return run(definition, params, triggerType, null, false, userId, username);
    }

    private WfInstance run(WfDefinition definition, Map<String, Object> params, String triggerType,
                           String startNodeId, boolean singleNode, Long userId, String username) {
        PreparedRun prepared = prepare(definition, params, triggerType, userId, username);
        return executePrepared(prepared, definition, startNodeId, singleNode);
    }

    /**
     * 异步执行并立即返回实例句柄（11.10 设计器实时可视化）：
     * 调用线程完成建图校验与实例落库（拿到 instanceId 即可订阅 SSE 事件流），
     * 执行在 taskExecutor 后台进行，节点状态经事件流推送。
     */
    public WfInstance runDetached(WfDefinition definition, Map<String, Object> params,
                                  String startNodeId, boolean singleNode) {
        PreparedRun prepared = prepare(definition, params, WfInstance.TRIGGER_MANUAL,
                SecurityUtils.getUserId(), SecurityUtils.getUsername());
        taskExecutor.execute(() -> {
            try {
                executePrepared(prepared, definition, startNodeId, singleNode);
            } catch (Exception e) {
                // prepare 段已消化常规失败，这里兜底执行段外的意外异常
                log.error("异步执行失败 instanceId={}：{}", prepared.instance.getInstanceId(), e.getMessage());
                WfInstance failed = prepared.instance;
                failed.setStatus(WfInstance.STATUS_FAILED);
                failed.setErrorMsg(truncate(e.getMessage()));
                failed.setEndTime(LocalDateTime.now());
                try {
                    instanceMapper.updateById(failed);
                } catch (Exception ignored) {
                    // 兜底失败仅记录
                }
            }
        });
        return prepared.instance;
    }

    /** 执行准备（同步段）：建图校验、实例落库（RUNNING）、上下文与系统变量注入 */
    private PreparedRun prepare(WfDefinition definition, Map<String, Object> params, String triggerType,
                                Long userId, String username) {
        if (definition == null || definition.getDefId() == null) {
            throw new BusinessException("流程定义不存在，无法执行");
        }
        GraphDef graph = parseGraph(definition);
        validate(graph);
        Map<String, Object> safeParams = params == null ? new LinkedHashMap<>() : new LinkedHashMap<>(params);

        // 1. 落库实例（RUNNING，含 def_version）
        WfInstance instance = new WfInstance();
        instance.setDefId(definition.getDefId());
        instance.setDefCode(definition.getDefCode());
        instance.setDefVersion(definition.getPublishedVersion());
        instance.setStatus(WfInstance.STATUS_RUNNING);
        instance.setCancelFlag(0);
        instance.setTriggerType(StrUtil.isBlank(triggerType) ? WfInstance.TRIGGER_MANUAL : triggerType);
        instance.setUserId(userId);
        instance.setUsername(username);
        instance.setStartTime(LocalDateTime.now());
        instance.setInputData(writeJson(safeParams));
        instance.setTokenTotal(0);
        instance.setCostMs(0);
        if (StrUtil.isNotBlank(username)) {
            instance.setCreateBy(username);
            instance.setUpdateBy(username);
        }
        instanceMapper.insert(instance);

        // 2. 系统变量注入（sys.*）
        Map<String, Object> sysVars = new LinkedHashMap<>();
        sysVars.put("sys.instanceId", instance.getInstanceId());
        if (userId != null) {
            sysVars.put("sys.userId", userId);
        }
        if (StrUtil.isNotBlank(username)) {
            sysVars.put("sys.username", username);
        }
        sysVars.put("sys.triggerType", instance.getTriggerType());
        sysVars.put("sys.startTime", instance.getStartTime().toString());
        safeParams.putAll(sysVars);

        WorkflowContext context = new WorkflowContext(instance, safeParams, objectMapper);
        // 快照/草稿携带的技能ID（versioning spec：非 null 时 LLM 节点按此注入技能，草稿改绑定不影响快照运行）
        context.setSnapshotSkillIds(definition.getSkillIds());
        return new PreparedRun(instance, context, graph, System.currentTimeMillis());
    }

    /** 执行已准备好的实例（异步/同步段）：调度运行、状态收口、实例回写（异常全部消化为实例状态） */
    private WfInstance executePrepared(PreparedRun prepared, WfDefinition definition,
                                        String startNodeId, boolean singleNode) {
        WfInstance instance = prepared.instance;
        WorkflowContext context = prepared.context;
        long flowStart = prepared.flowStart;

        GraphScheduler scheduler = new GraphScheduler(prepared.graph, instance.getInstanceId(), taskExecutor,
                executors::get, new NodeRunSinkImpl(), eventBus, nodeDefaults);
        schedulerRegistry.register(instance.getInstanceId(), scheduler);
        boolean cancelled = false;
        boolean waiting = false;
        try {
            if (StrUtil.isNotBlank(startNodeId)) {
                // 设计器调试（11.9）：从指定节点开始（单节点或可达子图）
                scheduler.runFrom(startNodeId, singleNode, context);
            } else {
                scheduler.run(context);
            }
            if (scheduler.isSuspended()) {
                // 人工介入暂停（4.6）：实例 WAITING，调度器保持注册，回复后 resumeInstance 续跑
                waiting = true;
                instance.setStatus(WfInstance.STATUS_WAITING);
                log.info("工作流等待人工回复 defId={} instanceId={}",
                        definition.getDefId(), instance.getInstanceId());
            } else {
                instance.setStatus(WfInstance.STATUS_SUCCESS);
                String finalOutput = context.getFinalOutput();
                if (StrUtil.isBlank(finalOutput)) {
                    finalOutput = writeValue(context.getLastOutput());
                }
                instance.setOutputData(buildOutputData(finalOutput));
                log.info("工作流执行成功 defId={} instanceId={} costMs={}",
                        definition.getDefId(), instance.getInstanceId(), costOf(flowStart));
            }
        } catch (Exception e) {
            if (scheduler.isCancelled()) {
                // 取消：实例 STOPPED（2.6）
                cancelled = true;
                instance.setStatus(WfInstance.STATUS_STOPPED);
                instance.setErrorMsg("实例已取消");
            } else {
                log.error("工作流执行失败 defId={} instanceId={}：{}",
                        definition.getDefId(), instance.getInstanceId(), e.getMessage());
                instance.setStatus(WfInstance.STATUS_FAILED);
                instance.setErrorMsg(truncate(e.getMessage()));
            }
        } finally {
            if (!waiting) {
                schedulerRegistry.unregister(instance.getInstanceId());
                if (eventBus != null) {
                    WorkflowEvent endEvent = WorkflowEvent.of(WorkflowEvent.TYPE_INSTANCE_END, instance.getInstanceId());
                    endEvent.setFinalStatus(instance.getStatus());
                    eventBus.publish(endEvent);
                    eventBus.complete(instance.getInstanceId());
                }
                instance.setEndTime(LocalDateTime.now());
            }
            instance.setCostMs(costOf(flowStart));
            instance.setTokenTotal(context.getTokenTotal());
            instance.setVariables(writeJson(context.getVariables()));
            if (StrUtil.isNotBlank(instance.getCreateBy())) {
                instance.setUpdateBy(instance.getCreateBy());
            }
            try {
                instanceMapper.updateById(instance);
            } catch (Exception e) {
                log.error("回写运行实例失败 instanceId={}：{}", instance.getInstanceId(), e.getMessage());
            }
        }
        return instance;
    }

    /** 执行准备结果（runDetached 拆分同步/异步段） */
    private static final class PreparedRun {
        final WfInstance instance;
        final WorkflowContext context;
        final GraphDef graph;
        final long flowStart;

        PreparedRun(WfInstance instance, WorkflowContext context, GraphDef graph, long flowStart) {
            this.instance = instance;
            this.context = context;
            this.graph = graph;
            this.flowStart = flowStart;
        }
    }

    // ============================ 人工介入恢复（4.6） ============================

    /**
     * 恢复等待人工回复的实例：把回复写入上下文并继续调度至结束
     *
     * <p>由 WfQuestionService.answer() 调用。继续执行在调用线程同步完成
     * （与 run() 同语义：失败也消化为实例状态，不抛出）。</p>
     *
     * @param instanceId 实例ID
     * @param nodeId     暂停的 question 节点ID
     * @param answer     人工回复内容
     * @return 继续执行后的实例（SUCCESS/FAILED），实例不存在或未在等待返回 null
     */
    public WfInstance resumeInstance(Long instanceId, String nodeId, Object answer) {
        GraphScheduler scheduler = schedulerRegistry.get(instanceId);
        if (scheduler == null) {
            return null;
        }
        WorkflowContext context = scheduler.resume(nodeId, answer);
        if (context == null) {
            return null;
        }
        WfInstance instance = instanceMapper.selectById(instanceId);
        if (instance == null) {
            return null;
        }
        long resumeStart = System.currentTimeMillis();
        instance.setStatus(WfInstance.STATUS_RUNNING);
        try {
            instanceMapper.updateById(instance);
            scheduler.run(context);
            if (scheduler.isSuspended()) {
                // 恢复后又遇到新的 question 节点：继续等待
                instance.setStatus(WfInstance.STATUS_WAITING);
            } else {
                instance.setStatus(WfInstance.STATUS_SUCCESS);
                String finalOutput = context.getFinalOutput();
                if (StrUtil.isBlank(finalOutput)) {
                    finalOutput = writeValue(context.getLastOutput());
                }
                instance.setOutputData(buildOutputData(finalOutput));
            }
        } catch (Exception e) {
            if (scheduler.isCancelled()) {
                instance.setStatus(WfInstance.STATUS_STOPPED);
                instance.setErrorMsg("实例已取消");
            } else {
                log.error("人工回复后继续执行失败 instanceId={}：{}", instanceId, e.getMessage());
                instance.setStatus(WfInstance.STATUS_FAILED);
                instance.setErrorMsg(truncate(e.getMessage()));
            }
        } finally {
            if (!scheduler.isSuspended()) {
                schedulerRegistry.unregister(instanceId);
                if (eventBus != null) {
                    WorkflowEvent endEvent = WorkflowEvent.of(WorkflowEvent.TYPE_INSTANCE_END, instanceId);
                    endEvent.setFinalStatus(instance.getStatus());
                    eventBus.publish(endEvent);
                    eventBus.complete(instanceId);
                }
                instance.setEndTime(LocalDateTime.now());
            }
            instance.setCostMs((instance.getCostMs() == null ? 0 : instance.getCostMs())
                    + (int) (System.currentTimeMillis() - resumeStart));
            instance.setTokenTotal(context.getTokenTotal());
            instance.setVariables(writeJson(context.getVariables()));
            try {
                instanceMapper.updateById(instance);
            } catch (Exception e) {
                log.error("回写恢复实例失败 instanceId={}：{}", instanceId, e.getMessage());
            }
        }
        return instance;
    }

    // ============================ 节点记录 Sink ============================

    /** wf_node_run 落库适配 */
    private class NodeRunSinkImpl implements GraphScheduler.NodeRunSink {
        @Override
        public void insert(WfNodeRun run) {
            nodeRunMapper.insert(run);
        }

        @Override
        public void update(WfNodeRun run) {
            nodeRunMapper.updateById(run);
        }
    }

    // ============================ 校验与解析 ============================

    /** 解析画布：优先用内存中的 graph 对象，其次反序列化 graph_json */
    private GraphDef parseGraph(WfDefinition definition) {
        if (definition.getGraph() != null && definition.getGraph().getNodes() != null
                && !definition.getGraph().getNodes().isEmpty()) {
            return definition.getGraph();
        }
        if (StrUtil.isBlank(definition.getGraphJson())) {
            throw new BusinessException("流程画布为空，请先在设计器中编排节点");
        }
        try {
            return objectMapper.readValue(definition.getGraphJson(), GraphDef.class);
        } catch (Exception e) {
            throw new BusinessException("流程画布 JSON 解析失败：" + e.getMessage());
        }
    }

    /** 画布校验：必须有 start 与 end；大模型 / 智能体节点必须有 userPrompt */
    private void validate(GraphDef graph) {
        if (graph == null || graph.getNodes() == null || graph.getNodes().isEmpty()) {
            throw new BusinessException("流程画布为空，请先在设计器中编排节点");
        }
        boolean hasStart = false;
        boolean hasEnd = false;
        for (GraphNode node : graph.getNodes()) {
            if (node == null || StrUtil.isBlank(node.getId())) {
                continue;
            }
            NodeType nodeType = NodeType.of(node.getType());
            if (nodeType == null) {
                throw new BusinessException("节点[" + node.getName() + "]配置了未知类型：" + node.getType());
            }
            if (nodeType == NodeType.START) {
                hasStart = true;
            }
            if (nodeType == NodeType.END) {
                hasEnd = true;
            }
            if (nodeType == NodeType.LLM) {
                Object userPrompt = node.getData() == null ? null : node.getData().get("userPrompt");
                if (userPrompt == null || StrUtil.isBlank(String.valueOf(userPrompt))) {
                    throw new BusinessException("节点[" + node.getName() + "]未配置 userPrompt（用户提示词），无法执行");
                }
            }
            if (nodeType == NodeType.AGENT) {
                // 4.8：智能体节点输入为 input（老画布兼容 userPrompt），二者有一即可
                Map<String, Object> data = node.getData() == null ? Map.of() : node.getData();
                boolean hasInput = StrUtil.isNotBlank(String.valueOf(data.getOrDefault("input", "")))
                        || StrUtil.isNotBlank(String.valueOf(data.getOrDefault("userPrompt", "")));
                if (!hasInput) {
                    throw new BusinessException("节点[" + node.getName() + "]未配置 input（输入内容），无法执行");
                }
            }
        }
        if (!hasStart) {
            throw new BusinessException("流程缺少【开始】节点");
        }
        if (!hasEnd) {
            throw new BusinessException("流程缺少【结束】节点");
        }
    }

    // ============================ 工具方法 ============================

    private int costOf(long startMillis) {
        long cost = System.currentTimeMillis() - startMillis;
        return (int) Math.min(cost, Integer.MAX_VALUE);
    }

    private String truncate(String text) {
        if (text == null) {
            return "未知错误";
        }
        return text.length() <= MAX_ERROR_LENGTH ? text : text.substring(0, MAX_ERROR_LENGTH) + "...";
    }

    /** 始终序列化为 JSON 字符串 */
    private String writeJson(Object value) {
        if (value == null) {
            return "{}";
        }
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            log.warn("变量快照序列化失败：{}", e.getMessage());
            return "{}";
        }
    }

    /** 字符串原样输出，其它对象转 JSON（便于前端时间线直接展示） */
    private String writeValue(Object value) {
        if (value == null) {
            return "";
        }
        if (value instanceof String text) {
            return text;
        }
        return writeJson(value);
    }

    /** 产出 output_data：能解析成 JSON 就存原样，否则存 JSON 字符串字面量 */
    private String buildOutputData(String finalOutput) {
        if (StrUtil.isBlank(finalOutput)) {
            return "{}";
        }
        String text = finalOutput.trim();
        boolean looksJson = (text.startsWith("{") && text.endsWith("}"))
                || (text.startsWith("[") && text.endsWith("]"));
        if (looksJson) {
            try {
                objectMapper.readTree(text);
                return text;
            } catch (Exception ignored) {
                // 不是合法 JSON，走字符串字面量
            }
        }
        return writeJson(finalOutput);
    }
}
