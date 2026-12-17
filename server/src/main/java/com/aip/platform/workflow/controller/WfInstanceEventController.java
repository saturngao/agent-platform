package com.aip.platform.workflow.controller;

import com.aip.platform.workflow.entity.WfInstance;
import com.aip.platform.workflow.engine.WorkflowEvent;
import com.aip.platform.workflow.engine.WorkflowEventBus;
import com.aip.platform.workflow.service.IWfInstanceService;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 工作流执行事件流（SSE）
 *
 * <p>订阅运行中实例：按发生顺序推送节点开始/完成/失败/跳过与实例结束事件；
 * 订阅已结束实例：立即推送结束事件并关闭流（graph-engine spec: Execution event stream）。</p>
 */
@Slf4j
@RestController
@RequestMapping("/api/workflow/inst")
@RequiredArgsConstructor
public class WfInstanceEventController {

    private final IWfInstanceService instanceService;

    private final WorkflowEventBus eventBus;

    private final ObjectMapper objectMapper;

    /** 心跳间隔（防止代理断开空闲连接） */
    private static final long HEARTBEAT_MS = 15_000;

    /** 活动订阅的取消句柄（emitter 结束时退订） */
    private final Map<Long, Runnable> unsubscribe = new ConcurrentHashMap<>();

    @GetMapping(value = "/{instanceId}/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter events(@PathVariable("instanceId") Long instanceId) {
        WfInstance instance = instanceService.selectDetail(instanceId);
        SseEmitter emitter = new SseEmitter(0L); // 不超时

        if (instance == null) {
            sendAndComplete(emitter, endEvent(instanceId, "NOT_FOUND", null));
            return emitter;
        }

        String status = instance.getStatus();
        if (!WfInstance.STATUS_RUNNING.equals(status) && !WfInstance.STATUS_WAITING.equals(status)) {
            // 已结束：立即推送结束事件并关闭
            sendAndComplete(emitter, endEvent(instanceId, status, instance.getErrorMsg()));
            return emitter;
        }

        // 运行中：订阅事件总线
        Runnable cancel = eventBus.subscribe(instanceId, event -> {
            try {
                emitter.send(SseEmitter.event()
                        .name(event.getType())
                        .data(objectMapper.writeValueAsString(event), MediaType.APPLICATION_JSON));
            } catch (IOException | IllegalStateException e) {
                log.debug("SSE 推送失败（客户端断开）instanceId={}：{}", instanceId, e.getMessage());
            }
        });
        unsubscribe.put(instanceId, cancel);

        // 结束事件后关闭（事件总线在实例结束时 complete，这里补 emitter 关闭）
        Runnable endHook = eventBus.subscribe(instanceId, event -> {
            if (WorkflowEvent.TYPE_INSTANCE_END.equals(event.getType())) {
                try {
                    emitter.send(SseEmitter.event()
                            .name(WorkflowEvent.TYPE_INSTANCE_END)
                            .data(objectMapper.writeValueAsString(event), MediaType.APPLICATION_JSON));
                } catch (IOException | IllegalStateException ignored) {
                    // 客户端已断开
                }
                complete(instanceId, emitter);
            }
        });

        emitter.onCompletion(() -> {
            cancel.run();
            endHook.run();
            unsubscribe.remove(instanceId);
        });
        emitter.onTimeout(() -> complete(instanceId, emitter));
        return emitter;
    }

    private WorkflowEvent endEvent(Long instanceId, String status, String errorMsg) {
        WorkflowEvent event = WorkflowEvent.of(WorkflowEvent.TYPE_INSTANCE_END, instanceId);
        event.setFinalStatus(status);
        event.setErrorMsg(errorMsg);
        return event;
    }

    private void sendAndComplete(SseEmitter emitter, WorkflowEvent event) {
        try {
            emitter.send(SseEmitter.event()
                    .name(event.getType())
                    .data(objectMapper.writeValueAsString(event), MediaType.APPLICATION_JSON));
        } catch (IOException ignored) {
            // 客户端断开
        }
        emitter.complete();
    }

    private void complete(Long instanceId, SseEmitter emitter) {
        Runnable cancel = unsubscribe.remove(instanceId);
        if (cancel != null) {
            cancel.run();
        }
        emitter.complete();
    }
}
