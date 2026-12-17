package com.aip.platform.workflow.engine;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 运行中图调度器注册表（实例 ID → 活动调度器）
 *
 * <p>引擎启动调度时注册、结束时移除；`stop()` 通过注册表找到运行中的调度器
 * 并请求取消（cancel_flag 语义：标志先行落库，调度器在节点边界消化）。</p>
 */
@Slf4j
@Component
public class GraphSchedulerRegistry {

    private final Map<Long, GraphScheduler> active = new ConcurrentHashMap<>();

    /** 注册运行中调度器（run 开始时调用） */
    public void register(Long instanceId, GraphScheduler scheduler) {
        if (instanceId != null && scheduler != null) {
            active.put(instanceId, scheduler);
        }
    }

    /** 注销（run 结束时调用，finally 保证） */
    public void unregister(Long instanceId) {
        if (instanceId != null) {
            active.remove(instanceId);
        }
    }

    /** 请求取消某实例的运行：返回是否找到运行中调度器并已发出取消 */
    public boolean cancel(Long instanceId) {
        GraphScheduler scheduler = instanceId == null ? null : active.get(instanceId);
        if (scheduler == null) {
            return false;
        }
        scheduler.cancel();
        log.info("已请求取消实例 instanceId={}", instanceId);
        return true;
    }

    /** 取运行中（含 WAITING 暂停）的调度器：人工回复恢复执行用 */
    public GraphScheduler get(Long instanceId) {
        return instanceId == null ? null : active.get(instanceId);
    }

    /** 当前运行中的实例数（监控用） */
    public int activeCount() {
        return active.size();
    }
}
