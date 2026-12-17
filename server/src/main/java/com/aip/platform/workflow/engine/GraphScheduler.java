package com.aip.platform.workflow.engine;

import cn.hutool.core.util.StrUtil;
import com.aip.platform.common.BusinessException;
import com.aip.platform.workflow.dto.GraphDef;
import com.aip.platform.workflow.dto.GraphEdge;
import com.aip.platform.workflow.dto.GraphNode;
import com.aip.platform.workflow.entity.WfNodeRun;
import lombok.extern.slf4j.Slf4j;

import java.time.LocalDateTime;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 图调度执行器（D1：入度表 + 就绪队列 + 并行提交）
 *
 * <p>从 start 节点出发：入度为 0 的节点入就绪队列，整批并行提交到 {@code taskExecutor}；
 * 节点完成后后继入度减 1，减到 0 入队；直到全部节点完成或发生失败/取消。</p>
 *
 * <p>并行与汇合：多条出边 → 多个后继同时就绪（并行分支）；多入边 → 全部前驱
 * SUCCESS/SKIPPED 后才入队（汇合等待）。</p>
 *
 * <p>旧条件节点兼容（2.2）：执行器通过 {@code context.setNextNodeId(target)} 或
 * {@code setNextHandle(branch_N)} 指定唯一后继时，调度器只放行该后继，
 * 其余出边目标级联标记 SKIPPED 并写 {@code wf_node_run} SKIPPED 记录；
 * 汇合计算时 SKIPPED 前驱视为已完成。</p>
 *
 * <p>节点错误处理（2.4）：{@code data.errorPolicy} 为 {@code fail}（默认，中断流程）/
 * {@code skip}（记 SKIPPED 输出 null，继续）/ {@code fallbackValue}（输出
 * {@code data.fallbackValue} 记 SUCCESS，继续）。</p>
 *
 * <p>超时与重试（2.5）：{@code data.timeoutMs}/{@code data.retryCount}/{@code data.retryIntervalMs}，
 * 未配置时取构造传入的默认值。超时用看门狗线程中断执行线程（Future.get 语义的轻量实现，
 * 不二次占用线程池）。</p>
 *
 * <p>取消（2.6）：{@link #cancel()} 置标志并中断全部运行中节点的工作线程，
 * 调度循环在节点边界检查标志，未开始节点不提交、不落记录。</p>
 *
 * <p>线程模型：调度循环在调用线程；节点任务在 {@code taskExecutor} 并行；
 * 完成回调（工作线程调用）与调度循环共用 {@code scheduleLock} 保证状态一致。</p>
 */
@Slf4j
public class GraphScheduler {

    /** 节点错误策略 */
    public static final String POLICY_FAIL = "fail";
    public static final String POLICY_SKIP = "skip";
    public static final String POLICY_FALLBACK_VALUE = "fallbackValue";

    /** 节点状态（内部）：未开始 */
    private static final String UNFINISHED = "UNFINISHED";
    private static final String RUNNING = "RUNNING";

    /** 单节点重试上限（防配置错误打死循环） */
    private static final int MAX_RETRY_LIMIT = 10;

    /** 超时看门狗（全实例共享，守护线程不阻塞退出） */
    private static final ScheduledExecutorService WATCHDOG =
            Executors.newSingleThreadScheduledExecutor(runnable -> {
                Thread thread = new Thread(runnable, "wf-node-watchdog");
                thread.setDaemon(true);
                return thread;
            });

    /** 条件路由捕获锁（并行的条件节点 set/take 路由必须原子，避免单值字段互串） */
    private final Object routingLock = new Object();

    private final Long instanceId;
    private final Executor executor;
    private final NodeExecutorRegistry registry;
    private final NodeRunSink sink;
    private final WorkflowEventBus eventBus;
    private final NodeDefaults defaults;

    /** 节点表：nodeId → 节点 */
    private final Map<String, GraphNode> nodes = new LinkedHashMap<>();

    /** 出边表（保留重复边） */
    private final Map<String, List<GraphEdge>> outEdges = new HashMap<>();

    /** 入度表（运行中递减） */
    private final Map<String, Integer> indegree = new ConcurrentHashMap<>();

    /** 已有「执行过（非分支级联跳过）」前驱完成的节点（决定入度归零时放行还是跳过） */
    private final Set<String> activePredNodes = ConcurrentHashMap.newKeySet();

    /** 节点状态：UNFINISHED/RUNNING/SUCCESS/FAILED/SKIPPED */
    private final Map<String, String> nodeStatus = new ConcurrentHashMap<>();

    /** 运行中节点的工作线程（取消时中断） */
    private final Map<String, Thread> workers = new ConcurrentHashMap<>();

    /** 就绪队列 */
    private final Deque<String> readyQueue = new ArrayDeque<>();

    /** 未完成计数（UNFINISHED + RUNNING） */
    private int unfinishedCount;

    /** 调度主锁 */
    private final Object scheduleLock = new Object();

    /** 首个失败原因（fail 策略时设置，后续节点不再提交） */
    private volatile Exception firstFailure;

    /** 取消标志 */
    private volatile boolean cancelled;

    /** 暂停标志（question 节点）：调度循环挂起，等待人工回复后恢复 */
    private volatile boolean suspended;

    /** 暂停原因（questionId），恢复后清理 */
    private volatile Long suspendedQuestionId;

    /** 暂停时暂存的运行上下文（恢复后由独立线程继续 run） */
    private WorkflowContext suspendedContext;

    /** 恢复标记：resume() 置位后 run() 不再重加 start 节点 */
    private volatile boolean resumedFromSuspend;

    /** 执行顺序计数器 */
    private final AtomicInteger seqCounter = new AtomicInteger(0);

    // ============================ 构造与建图 ============================

    public GraphScheduler(GraphDef graph, Long instanceId, Executor executor,
                          NodeExecutorRegistry registry, NodeRunSink sink,
                          WorkflowEventBus eventBus, NodeDefaults defaults) {
        this.instanceId = instanceId;
        this.executor = executor;
        this.registry = registry;
        this.sink = sink;
        this.eventBus = eventBus;
        this.defaults = defaults == null ? new NodeDefaults() : defaults;
        buildGraph(graph);
    }

    private void buildGraph(GraphDef graph) {
        if (graph == null || graph.getNodes() == null || graph.getNodes().isEmpty()) {
            throw new BusinessException("画布节点为空");
        }
        Map<String, List<String>> inEdges = new HashMap<>();
        for (GraphNode node : graph.getNodes()) {
            if (node == null || StrUtil.isBlank(node.getId())) {
                continue;
            }
            nodes.put(node.getId(), node);
        }
        if (graph.getEdges() != null) {
            for (GraphEdge edge : graph.getEdges()) {
                if (edge == null || StrUtil.isBlank(edge.getSource()) || StrUtil.isBlank(edge.getTarget())) {
                    continue;
                }
                if (!nodes.containsKey(edge.getSource()) || !nodes.containsKey(edge.getTarget())) {
                    continue;
                }
                outEdges.computeIfAbsent(edge.getSource(), k -> new ArrayList<>()).add(edge);
                inEdges.computeIfAbsent(edge.getTarget(), k -> new ArrayList<>()).add(edge.getSource());
            }
        }
        for (String nodeId : nodes.keySet()) {
            List<String> preds = inEdges.get(nodeId);
            indegree.put(nodeId, preds == null ? 0 : preds.size());
        }
        unfinishedCount = nodes.size();
        nodeStatus.putAll(nodes.keySet().stream()
                .collect(java.util.stream.Collectors.toMap(k -> k, k -> UNFINISHED)));
    }

    // ============================ 调度循环 ============================

    /**
     * 执行调度（调用线程阻塞至结束或人工介入暂停）
     *
     * <p>question 节点暂停语义（4.6）：执行器抛出 {@link QuestionPendingException} 时，
     * 调度挂起并记录 {@code suspendedContext}，run() 返回（实例落 WAITING，调度器保持注册）。
     * 人工回复后由引擎经 {@link #resume(String, Object)} 在独立线程继续执行。</p>
     *
     * @param context 运行上下文
     * @throws Exception fail 策略下的首个节点失败异常；或存在不可达节点（环路）
     */
    public void run(WorkflowContext context) throws Exception {
        String startId = findStartId();
        if (startId == null) {
            throw new BusinessException("流程缺少【开始】节点");
        }
        synchronized (scheduleLock) {
            boolean firstRun = suspendedContext == null && !resumedFromSuspend;
            if (firstRun) {
                readyQueue.add(startId);
            }
        }
        scheduleLoop(context);
    }

    /**
     * 从指定节点开始执行（11.9 设计器「从某节点开始运行 / 单节点调试」）。
     *
     * <p>{@code singleNode=true} 只执行该节点；否则执行其可达子图。
     * 范围外的节点级联 SKIPPED（写 wf_node_run 记录，汇合时视为已完成前驱），
     * 起始节点直接入就绪队列。仍要求图中存在 start 节点（引擎侧统一校验）。</p>
     */
    public void runFrom(String startNodeId, boolean singleNode, WorkflowContext context) throws Exception {
        GraphNode target = nodes.get(startNodeId);
        if (target == null) {
            throw new BusinessException("起始节点不存在：" + startNodeId);
        }
        Set<String> scope = singleNode ? Set.of(startNodeId) : reachableFrom(startNodeId);
        synchronized (scheduleLock) {
            // 两阶段：先把范围外节点全部置 SKIPPED（写记录），再统一放行后继——
            // 避免先跳过的节点把"随后才被跳过"的后继提前塞进就绪队列
            for (String nodeId : nodes.keySet()) {
                if (!scope.contains(nodeId)) {
                    markSkippedOnly(nodeId);
                }
            }
            for (String nodeId : nodes.keySet()) {
                if (!scope.contains(nodeId)) {
                    decrementSuccessors(nodeId, true);
                }
            }
            // 起始节点未因前驱放行入队时，直接补入（避免重复）
            if (!readyQueue.contains(startNodeId)) {
                readyQueue.add(startNodeId);
            }
        }
        scheduleLoop(context);
    }

    /** 从某节点向下可达的节点集合（含自身） */
    private Set<String> reachableFrom(String startNodeId) {
        Set<String> reachable = new HashSet<>();
        Deque<String> queue = new ArrayDeque<>();
        reachable.add(startNodeId);
        queue.add(startNodeId);
        while (!queue.isEmpty()) {
            String cur = queue.poll();
            for (GraphEdge edge : outEdges.getOrDefault(cur, List.of())) {
                if (reachable.add(edge.getTarget())) {
                    queue.add(edge.getTarget());
                }
            }
        }
        return reachable;
    }

    /** 调度主循环（run / runFrom 共用） */
    private void scheduleLoop(WorkflowContext context) throws Exception {
        while (true) {
            List<String> batch;
            synchronized (scheduleLock) {
                while (readyQueue.isEmpty()) {
                    if (unfinishedCount <= 0) {
                        return; // 全部完成
                    }
                    if (firstFailure != null || cancelled) {
                        awaitInFlight();
                        rethrowFirstFailure();
                        return;
                    }
                    if (suspended) {
                        // 人工介入暂停：挂起 run() 返回（恢复后由引擎另起线程继续）
                        suspendedContext = context;
                        return;
                    }
                    if (!anyRunning()) {
                        // 无就绪、无运行中、有未完成 = 不可达（环路或前驱失败阻断）
                        throw new BusinessException(unfinishedCount + " 个节点不可达（可能存在环路或被失败前驱阻断）");
                    }
                    waitForNode();
                }
                if (firstFailure != null || cancelled) {
                    awaitInFlight();
                    rethrowFirstFailure();
                    return;
                }
                batch = new ArrayList<>();
                while (!readyQueue.isEmpty()) {
                    batch.add(readyQueue.poll());
                }
            }
            for (String nodeId : batch) {
                submitNode(nodeId, context);
            }
        }
    }

    /** fail 策略：把首个失败异常抛给调用方（引擎转成实例 FAILED） */
    private void rethrowFirstFailure() throws Exception {
        if (firstFailure != null) {
            throw firstFailure;
        }
    }

    /** 等待任一运行中节点完成（回调里 notifyAll） */
    private void waitForNode() {
        try {
            scheduleLock.wait(1000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            cancelled = true;
        }
    }

    /** 失败/取消后等在途节点收尾 */
    private void awaitInFlight() {
        synchronized (scheduleLock) {
            long deadline = System.currentTimeMillis() + 60_000;
            while (anyRunning() && System.currentTimeMillis() < deadline) {
                try {
                    scheduleLock.wait(500);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
            if (anyRunning()) {
                log.warn("在途节点未在 60s 内收尾，放弃等待 instanceId={}", instanceId);
            }
        }
    }

    private boolean anyRunning() {
        return nodeStatus.values().stream().anyMatch(RUNNING::equals);
    }

    /** 提交节点任务 */
    private void submitNode(String nodeId, WorkflowContext context) {
        synchronized (scheduleLock) {
            nodeStatus.put(nodeId, RUNNING);
        }
        GraphNode node = nodes.get(nodeId);
        executor.execute(() -> new NodeTask(nodeId, node, context).run());
    }

    // ============================ 节点任务 ============================

    /** 节点任务：执行（含重试/超时）→ 落记录 → 发布事件 → 回调调度 */
    private class NodeTask {
        private final String nodeId;
        private final GraphNode node;
        private final WorkflowContext context;
        private final NodeType nodeType;

        NodeTask(String nodeId, GraphNode node, WorkflowContext context) {
            this.nodeId = nodeId;
            this.node = node;
            this.context = context;
            this.nodeType = NodeType.of(node.getType());
            if (nodeType == null) {
                throw new IllegalArgumentException("节点[" + node.getName() + "]配置了未知类型：" + node.getType());
            }
        }

        void run() {
            workers.put(nodeId, Thread.currentThread());
            WfNodeRun run = null;
            long nodeStart = System.currentTimeMillis();
            try {
                run = newRun();
                sink.insert(run);
                publish(WorkflowEvent.TYPE_NODE_START, run);

                Outcome outcome = executeWithRetry();
                // 人工介入暂停（4.6）：抛 QuestionPendingException 的节点落 WAITING 后挂起调度，
                // 恢复时 resume() 把节点重新入队，第二次执行从 context 读到人工回复后正常完成
                if (outcome.error instanceof QuestionPendingException pending) {
                    run.setStatus(WfNodeRun.STATUS_WAITING);
                    run.setCostMs((int) (System.currentTimeMillis() - nodeStart));
                    run.setEndTime(LocalDateTime.now());
                    sink.update(run);
                    publish(WorkflowEvent.TYPE_NODE_SKIPPED, run);
                    suspend(pending.getQuestionId());
                    return;
                }
                // 错误处理策略（2.4）：FAILED 时按 errorPolicy 转换终态
                if ("FAILED".equals(outcome.status)) {
                    outcome = applyErrorPolicy(nodeId, outcome);
                }
                run.setCostMs((int) (System.currentTimeMillis() - nodeStart));
                run.setEndTime(LocalDateTime.now());
                applyOutcome(run, outcome);
                sink.update(run);
                publish(outcomeEvent(outcome.status), run);
                onNodeCompleted(nodeId, outcome);
            } catch (Throwable t) {
                log.error("节点任务异常 nodeId={}：{}", nodeId, t.getMessage(), t);
                if (run == null) {
                    run = newRun();
                    sink.insert(run);
                }
                run.setCostMs((int) (System.currentTimeMillis() - nodeStart));
                run.setStatus(WfNodeRun.STATUS_FAILED);
                run.setErrorMsg(truncate(t.getMessage()));
                run.setEndTime(LocalDateTime.now());
                sink.update(run);
                Exception ex = t instanceof Exception e ? e : new BusinessException(String.valueOf(t));
                onNodeCompleted(nodeId, Outcome.failed(ex));
            } finally {
                workers.remove(nodeId);
            }
        }

        /**
         * 错误处理策略（graph-engine spec: Node error handling policy）：
         * <ul>
         *   <li>{@code skip}：终态 SKIPPED，输出 null，后续节点继续</li>
         *   <li>{@code fallbackValue}：终态 SUCCESS，输出 data.fallbackValue，后续节点继续</li>
         *   <li>{@code fail}（默认）：保持 FAILED，中断流程</li>
         * </ul>
         */
        private Outcome applyErrorPolicy(String failedNodeId, Outcome failed) {
            String policy = errorPolicy();
            switch (policy) {
                case POLICY_SKIP -> {
                    log.info("节点[{}]失败按 skip 策略跳过：{}", node.getName(),
                            failed.error == null ? "" : failed.error.getMessage());
                    Outcome skipped = new Outcome();
                    skipped.status = "SKIPPED";
                    skipped.output = null;
                    skipped.attempt = failed.attempt;
                    // SKIPPED 也写入输出表（null），供下游 {{nodeId}} 引用得到 null
                    context.setNodeOutput(failedNodeId, (String) null);
                    return skipped;
                }
                case POLICY_FALLBACK_VALUE -> {
                    Object fallback = node.getData() == null ? null : node.getData().get("fallbackValue");
                    log.info("节点[{}]失败按 fallbackValue 策略输出默认值：{}", node.getName(), fallback);
                    context.setNodeOutput(failedNodeId, fallback);
                    Outcome recovered = new Outcome();
                    recovered.status = "SUCCESS_WITH_FALLBACK";
                    recovered.output = fallback;
                    recovered.attempt = failed.attempt;
                    return recovered;
                }
                default -> {
                    return failed;
                }
            }
        }

        private WfNodeRun newRun() {
            WfNodeRun run = new WfNodeRun();
            run.setInstanceId(instanceId);
            run.setNodeId(node.getId());
            run.setNodeName(node.getName());
            run.setNodeType(nodeType.getCode());
            run.setStatus(WfNodeRun.STATUS_RUNNING);
            run.setSeqNo(seqCounter.incrementAndGet());
            run.setRetryCount(0);
            run.setTokens(0);
            run.setCostMs(0);
            run.setStartTime(LocalDateTime.now());
            run.setErrorPolicy(errorPolicy());
            return run;
        }

        // ---------- 执行（重试 + 超时看门狗） ----------

        private Outcome executeWithRetry() {
            int retries = Math.min(retryCount(), MAX_RETRY_LIMIT);
            long interval = retryIntervalMs();
            long timeoutMs = timeoutMs();
            int attempt = 0;
            Exception lastError = null;
            while (attempt <= retries) {
                if (cancelled) {
                    return Outcome.failed(new BusinessException("实例已取消，节点[" + node.getName() + "]停止执行"));
                }
                if (attempt > 0 && interval > 0) {
                    try {
                        Thread.sleep(interval);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        return Outcome.failed(new BusinessException("重试等待被中断"));
                    }
                }
                int finalAttempt = attempt;
                // 超时看门狗：捕获工作线程引用（lambda 内 Thread.currentThread() 是看门狗线程！）
                Thread workerThread = Thread.currentThread();
                java.util.concurrent.atomic.AtomicBoolean attemptDone =
                        new java.util.concurrent.atomic.AtomicBoolean(false);
                ScheduledFuture<?> watchdog = timeoutMs > 0
                        ? WATCHDOG.schedule(() -> {
                            if (!attemptDone.get()) {
                                workerThread.interrupt();
                            }
                        }, timeoutMs, TimeUnit.MILLISECONDS)
                        : null;
                Exception error = null;
                String routingNext = null;
                String routingHandle = null;
                try {
                    context.setLastModelId(null);
                    int tokensBefore = context.root().getTokenTotal();
                    // 条件节点：execute + 捕获路由必须原子（单值字段，并行条件节点防互串）
                    if (nodeType == NodeType.CONDITION) {
                        synchronized (routingLock) {
                            registry.get(nodeType.getCode()).execute(node, context);
                            routingNext = context.takeNextNodeId();
                            routingHandle = context.takeNextHandle();
                        }
                    } else {
                        registry.get(nodeType.getCode()).execute(node, context);
                    }
                    // 输出优先取 nodeOutputs（keyed，并行安全），兜底 lastOutput
                    Object output = context.getNodeOutputs().get(nodeId);
                    if (output == null) {
                        output = context.getLastOutput();
                    }
                    Outcome ok = Outcome.success(output, routingNext, routingHandle,
                            context.root().getTokenTotal() - tokensBefore, context.getLastModelId());
                    ok.attempt = finalAttempt;
                    return ok;
                } catch (Exception e) {
                    error = e;
                    lastError = e;
                    log.info("节点[{}]第 {} 次执行失败：{}", node.getName(), finalAttempt + 1, e.getMessage());
                    if (e instanceof InterruptedException) {
                        Thread.currentThread().interrupt();
                    }
                } finally {
                    attemptDone.set(true);
                    if (watchdog != null) {
                        watchdog.cancel(false);
                        // 清掉迟到的中断标记，避免污染下一次尝试
                        Thread.interrupted();
                    }
                }
                attempt++;
            }
            Outcome failed = Outcome.failed(lastError == null
                    ? new BusinessException("节点[" + node.getName() + "]执行失败") : lastError);
            failed.attempt = retries;
            return failed;
        }

        // ---------- 结果落记录 ----------

        private void applyOutcome(WfNodeRun run, Outcome outcome) {
            switch (outcome.status) {
                case "SUCCESS" -> {
                    run.setStatus(WfNodeRun.STATUS_SUCCESS);
                    run.setOutputData(writeValue(outcome.output));
                    run.setTokens(outcome.tokens);
                    run.setModelId(outcome.modelId);
                }
                case "SKIPPED" -> {
                    run.setStatus(WfNodeRun.STATUS_SKIPPED);
                    run.setOutputData(null);
                }
                case "SUCCESS_WITH_FALLBACK" -> {
                    run.setStatus(WfNodeRun.STATUS_SUCCESS);
                    run.setOutputData(writeValue(outcome.output));
                }
                default -> {
                    run.setStatus(WfNodeRun.STATUS_FAILED);
                    run.setErrorMsg(truncate(outcome.error == null ? null : outcome.error.getMessage()));
                }
            }
            run.setRetryCount(outcome.retryCount());
        }

        private String outcomeEvent(String status) {
            return switch (status) {
                case "FAILED" -> WorkflowEvent.TYPE_NODE_FAILED;
                case "SKIPPED" -> WorkflowEvent.TYPE_NODE_SKIPPED;
                default -> WorkflowEvent.TYPE_NODE_END;
            };
        }

        // ---------- 节点级配置 ----------

        private String errorPolicy() {
            String policy = strData("errorPolicy");
            return policy.isEmpty() ? defaults.errorPolicy : policy;
        }

        private int retryCount() {
            Integer value = NodeData.toInteger(node.getData() == null ? null : node.getData().get("retryCount"));
            return value == null ? defaults.retryCount : value;
        }

        private long retryIntervalMs() {
            Integer value = NodeData.toInteger(node.getData() == null ? null : node.getData().get("retryIntervalMs"));
            return value == null ? defaults.retryIntervalMs : value;
        }

        private long timeoutMs() {
            Integer value = NodeData.toInteger(node.getData() == null ? null : node.getData().get("timeoutMs"));
            return value == null || value <= 0 ? defaults.timeoutMs : value;
        }

        private String strData(String key) {
            Object value = node.getData() == null ? null : node.getData().get(key);
            return value == null ? "" : String.valueOf(value).trim();
        }

        private String writeValue(Object value) {
            if (value == null) {
                return "";
            }
            if (value instanceof String text) {
                return text;
            }
            return context.stringify(value);
        }
    }

    // ============================ 完成回调（工作线程 → 调度线程） ============================

    /** 节点完成：状态登记 → 路由裁决 → 后继入度 → 唤醒调度 */
    private void onNodeCompleted(String nodeId, Outcome outcome) {
        synchronized (scheduleLock) {
            nodeStatus.put(nodeId, outcome.status);
            unfinishedCount--;

            if ("FAILED".equals(outcome.status) && firstFailure == null) {
                firstFailure = outcome.error;
            }

            // 路由：有显式走向（条件节点）→ 只放行唯一后继，其余级联 SKIPPED；
            // NO_SUCCESSOR（未命中任何分支且无 defaultTarget 兜底）→ 后继全部跳过，流程自然结束
            String selected = resolveSelectedSuccessor(nodeId, outcome);
            if (NO_SUCCESSOR.equals(selected)) {
                for (GraphEdge edge : outEdges.getOrDefault(nodeId, List.of())) {
                    markSkippedCascade(edge.getTarget());
                }
            } else if (selected != null) {
                for (GraphEdge edge : outEdges.getOrDefault(nodeId, List.of())) {
                    if (!selected.equals(edge.getTarget())) {
                        markSkippedCascade(edge.getTarget());
                    }
                }
            }

            // FAILED 不放行后继（fail 策略）；SUCCESS / 错误策略 SKIPPED 均视为「执行过」前驱放行
            if (!"FAILED".equals(outcome.status)) {
                decrementSuccessors(nodeId, true);
            }

            if (firstFailure != null) {
                drainReadyQueueToSkippedInternal();
            }
            scheduleLock.notifyAll();
        }
    }

    /**
     * 解析条件节点的唯一放行后继
     *
     * <p>优先级与旧引擎一致：nextNodeId → nextHandle 对应边 → 分支表 target →
     * branch_0..N 出边 → branch_default 出边 → 第一条出边。未设置走向（非条件节点）返回 null，
     * 全部后继放行（并行分支）。</p>
     *
     * <p>返回 {@link #NO_SUCCESSOR} 表示「流程自然结束」：条件未命中任何分支且未配置
     * defaultTarget（ConditionExecutor 设置 branch_default 兜底 handle）而画布上没有
     * 「默认」出口连线时，旧引擎语义是不放行任何后继（{@code ConditionExecutor}：
     * 流程在该节点后自然结束），不得回落第一条出边。</p>
     */
    private static final String NO_SUCCESSOR = "\u0000__no_successor__";

    private static final String DEFAULT_BRANCH_HANDLE = "branch_default";

    private String resolveSelectedSuccessor(String nodeId, Outcome outcome) {
        if (StrUtil.isBlank(outcome.routingNext) && StrUtil.isBlank(outcome.routingHandle)) {
            return null;
        }
        List<GraphEdge> edges = outEdges.getOrDefault(nodeId, List.of());
        if (edges.isEmpty()) {
            return null;
        }
        if (StrUtil.isNotBlank(outcome.routingNext)) {
            for (GraphEdge edge : edges) {
                if (outcome.routingNext.equals(edge.getTarget())) {
                    return edge.getTarget();
                }
            }
        }
        if (StrUtil.isNotBlank(outcome.routingHandle)) {
            for (GraphEdge edge : edges) {
                if (outcome.routingHandle.equals(edge.getSourceHandle())) {
                    return edge.getTarget();
                }
            }
            // 未命中任何分支且无 defaultTarget：无「默认」出口连线 → 流程自然结束
            if (DEFAULT_BRANCH_HANDLE.equals(outcome.routingHandle)) {
                return NO_SUCCESSOR;
            }
        }
        // 兜底：第一条出边（旧画布"命中分支 → 第一条出边"规则）
        return edges.get(0).getTarget();
    }

    /** 级联 SKIPPED：条件分支未选中的后继及其独占下游 */
    private void markSkippedCascade(String nodeId) {
        String status = nodeStatus.get(nodeId);
        if (status == null || !UNFINISHED.equals(status)) {
            return;
        }
        markSkippedOnly(nodeId);
        // 分支未选中的跳过不算「执行过」前驱：入度照减，但后继是否放行见 decrementSuccessors(activePred=false)
        decrementSuccessors(nodeId, false);
    }

    /** 单节点置 SKIPPED（写记录、发事件），不处理其后继（runFrom 两阶段用） */
    private void markSkippedOnly(String nodeId) {
        String status = nodeStatus.get(nodeId);
        if (status == null || !UNFINISHED.equals(status)) {
            return;
        }
        nodeStatus.put(nodeId, "SKIPPED");
        unfinishedCount--;

        WfNodeRun run = new WfNodeRun();
        run.setInstanceId(instanceId);
        GraphNode node = nodes.get(nodeId);
        run.setNodeId(nodeId);
        run.setNodeName(node == null ? nodeId : node.getName());
        run.setNodeType(node == null ? "unknown" : node.getType());
        run.setStatus(WfNodeRun.STATUS_SKIPPED);
        run.setSeqNo(seqCounter.incrementAndGet());
        run.setStartTime(LocalDateTime.now());
        run.setEndTime(LocalDateTime.now());
        sink.insert(run);
        publish(WorkflowEvent.TYPE_NODE_SKIPPED, run);
    }

    /**
     * 前驱完成（SUCCESS / 错误策略跳过 / runFrom 范围外跳过）：后继入度 -1，减到 0 入就绪队列。
     *
     * <p>{@code activePred=true} 表示该前驱「执行过」（或按语义应继续放行，如 runFrom 范围外前驱、
     * 错误策略 skip 的节点）；{@code false} 表示分支未选中的级联跳过。后继入度归零时：</p>
     * <ul>
     *   <li>存在任一执行过的前驱 → 正常放行（汇合等待语义，与旧引擎一致）</li>
     *   <li>所有前驱均为级联跳过 → 该后继一并跳过（旧引擎「流程自然结束」语义，
     *       条件未命中且无 defaultTarget 时后继不应执行）</li>
     * </ul>
     */
    private void decrementSuccessors(String nodeId, boolean activePred) {
        for (GraphEdge edge : outEdges.getOrDefault(nodeId, List.of())) {
            String target = edge.getTarget();
            String status = nodeStatus.get(target);
            if (!UNFINISHED.equals(status)) {
                continue; // 已终态（含已跳过）不重复处理
            }
            Integer remain = indegree.get(target);
            if (remain == null) {
                continue;
            }
            int newRemain = Math.max(remain - 1, 0);
            indegree.put(target, newRemain);
            if (activePred) {
                activePredNodes.add(target);
            }
            if (newRemain == 0) {
                if (activePredNodes.contains(target)) {
                    readyQueue.add(target);
                } else {
                    markSkippedCascade(target);
                }
            }
        }
    }

    /** fail 策略触发中止：清空就绪队列（未开始节点不执行、不落记录） */
    private void drainReadyQueueToSkippedInternal() {
        readyQueue.clear();
    }

    // ============================ 取消 ============================

    /** 请求取消：置标志 + 中断运行中节点的工作线程，未开始节点不再提交 */
    public void cancel() {
        this.cancelled = true;
        for (Thread worker : workers.values()) {
            worker.interrupt();
        }
        synchronized (scheduleLock) {
            readyQueue.clear();
            scheduleLock.notifyAll();
        }
    }

    // ============================ 人工介入暂停/恢复（4.6） ============================

    /** 当前是否处于人工介入暂停（供问题服务判断实例状态） */
    public boolean isSuspended() {
        return suspended;
    }

    /** 暂停中的问题ID（无暂停返回 null） */
    public Long getSuspendedQuestionId() {
        return suspendedQuestionId;
    }

    /** 挂起调度：question 节点执行器抛 QuestionPendingException 后由节点任务调用 */
    private void suspend(Long questionId) {
        synchronized (scheduleLock) {
            this.suspended = true;
            this.suspendedQuestionId = questionId;
            scheduleLock.notifyAll();
        }
    }

    /**
     * 恢复执行：把人工回复写入上下文变量、暂停节点重新入队、唤醒调度循环。
     *
     * <p>question 节点第二次执行时从变量池读到 answer 直接成功返回（QuestionExecutor 约定）。
     * 返回暂存的上下文供调用方在独立线程继续 {@code run(context)}。</p>
     *
     * @param nodeId 暂停的节点ID
     * @param answer 人工回复内容
     * @return 暂存的运行上下文（未暂停时返回 null）
     */
    public WorkflowContext resume(String nodeId, Object answer) {
        WorkflowContext ctx;
        synchronized (scheduleLock) {
            if (!suspended) {
                return null;
            }
            this.suspended = false;
            this.suspendedQuestionId = null;
            this.resumedFromSuspend = true;
            if (nodeId != null) {
                readyQueue.add(nodeId);
            }
            ctx = this.suspendedContext;
            scheduleLock.notifyAll();
        }
        // 人工回复写入变量池（question 节点二次执行读取）
        if (ctx != null && answer != null) {
            ctx.putVariable(nodeId + ".answer", answer);
            ctx.setNodeOutput(nodeId, answer);
        }
        return ctx;
    }

    // ============================ 查询 ============================

    public String getNodeStatus(String nodeId) {
        return nodeStatus.get(nodeId);
    }

    public boolean isCancelled() {
        return cancelled;
    }

    public Exception getFirstFailure() {
        return firstFailure;
    }

    /** run() 结束后的最终判定：fail 抛首个异常，取消返回 null，全部完成返回 null */
    void rethrowIfFailed() throws Exception {
        if (firstFailure != null) {
            throw firstFailure;
        }
    }

    // ============================ 事件与工具 ============================

    private void publish(String type, WfNodeRun run) {
        if (eventBus != null) {
            eventBus.publish(WorkflowEvent.node(type, instanceId, run));
        }
    }

    private String findStartId() {
        for (Map.Entry<String, GraphNode> entry : nodes.entrySet()) {
            if (NodeType.of(entry.getValue().getType()) == NodeType.START) {
                return entry.getKey();
            }
        }
        return null;
    }

    private String truncate(String text) {
        if (text == null) {
            return "未知错误";
        }
        return text.length() <= 1800 ? text : text.substring(0, 1800) + "...";
    }

    // ============================ 结果对象 ============================

    /** 节点执行结果（含错误策略处理后的终态） */
    static class Outcome {
        /** 终态：SUCCESS / SKIPPED / SUCCESS_WITH_FALLBACK / FAILED */
        String status;
        Object output;
        Exception error;
        String routingNext;
        String routingHandle;
        int tokens;
        Long modelId;
        int attempt;

        static Outcome success(Object output, String routingNext, String routingHandle, int tokens, Long modelId) {
            Outcome o = new Outcome();
            o.status = "SUCCESS";
            o.output = output;
            o.routingNext = routingNext;
            o.routingHandle = routingHandle;
            o.tokens = tokens;
            o.modelId = modelId;
            return o;
        }

        static Outcome failed(Exception error) {
            Outcome o = new Outcome();
            o.status = "FAILED";
            o.error = error;
            return o;
        }

        int retryCount() {
            return attempt;
        }
    }

    // ============================ 扩展接口 ============================

    /** 节点执行器注册表 */
    public interface NodeExecutorRegistry {
        NodeExecutor get(String typeCode);
    }

    /** 节点运行记录落地 */
    public interface NodeRunSink {
        void insert(WfNodeRun run);

        void update(WfNodeRun run);
    }

    /** 节点默认配置（来自 application.yml 的 platform.workflow.executor.*） */
    public static class NodeDefaults {
        private long timeoutMs = 0;
        private int retryCount = 0;
        private long retryIntervalMs = 1000;
        private String errorPolicy = POLICY_FAIL;

        public static NodeDefaults of(long timeoutMs, int retryCount, long retryIntervalMs, String errorPolicy) {
            NodeDefaults d = new NodeDefaults();
            d.timeoutMs = timeoutMs;
            d.retryCount = retryCount;
            d.retryIntervalMs = retryIntervalMs;
            d.errorPolicy = errorPolicy;
            return d;
        }
    }
}
