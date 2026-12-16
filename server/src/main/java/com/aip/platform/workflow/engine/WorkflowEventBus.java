package com.aip.platform.workflow.engine.executor;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 工作流执行事件总线（实例 ID → 订阅者列表）
 *
 * <p>调度器发布事件；SSE 端点订阅。实例结束后自动清理订阅。
 * 事件按发布顺序投递（单线程调度循环内发布，天然有序）。</p>
 */
@Slf4j
@Component
public class WorkflowEventBus {

    /** 实例ID → 订阅者列表 */
    private final Map<Long, List<Listener>> subscribers = new ConcurrentHashMap<>();

    /** 函数式订阅接口 */
    @FunctionalInterface
    public interface Listener {
        void onEvent(WorkflowEvent event);
    }

    /**
     * 订阅实例事件
     *
     * @param instanceId 实例ID
     * @param listener   订阅者
     * @return 取消订阅句柄
     */
    public Runnable subscribe(Long instanceId, Listener listener) {
        List<Listener> list = subscribers.computeIfAbsent(instanceId, key -> new CopyOnWriteArrayList<>());
        list.add(listener);
        return () -> list.remove(listener);
    }

    /**
     * 发布事件：按注册顺序同步回调
     */
    public void publish(WorkflowEvent event) {
        if (event == null || event.getInstanceId() == null) {
            return;
        }
        List<Listener> list = subscribers.get(event.getInstanceId());
        if (list == null || list.isEmpty()) {
            return;
        }
        for (Listener listener : list) {
            try {
                listener.onEvent(event);
            } catch (Exception e) {
                log.warn("事件订阅者回调异常 instanceId={}：{}", event.getInstanceId(), e.getMessage());
            }
        }
    }

    /** 实例结束后清理订阅（订阅者收到 instance_end 后流会关闭） */
    public void complete(Long instanceId) {
        subscribers.remove(instanceId);
    }

    /** 当前订阅数（监控用） */
    public int subscriberCount() {
        return subscribers.size();
    }
}