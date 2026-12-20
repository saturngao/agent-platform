package com.aip.platform.agent.runtime;

import lombok.extern.slf4j.Slf4j;
import reactor.core.publisher.FluxSink;

import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * 流式链路事件监听器（7.7，spec: Streaming reply）
 *
 * <p>实现 {@link AgentEventListener}：runtime 回调到达时编码成 JSON 事件。
 * 两种消费模式：</p>
 * <ul>
 *   <li>实时模式（{@link #attach(FluxSink)}）：事件直接推给 Reactor sink，
 *       SSE 客户端在工具执行期间就能看到"正在调用工具"。</li>
 *   <li>队列模式（默认）：事件入队由调用方轮询，同步测试用。</li>
 * </ul>
 */
@Slf4j
public class StreamEventListener implements AgentEventListener {

    /** 事件队列结束标记（队列模式消费侧据此 complete） */
    public static final String POISON = "__STREAM_END__";

    private final AgentStreamEvents encoder;
    private final Queue<String> queue = new ConcurrentLinkedQueue<>();

    /** 实时模式下的 Reactor sink（null = 队列模式） */
    private volatile FluxSink<String> sink;

    public StreamEventListener(AgentStreamEvents encoder) {
        this.encoder = encoder;
    }

    /** 切换到实时模式：事件直接透传给 sink */
    public StreamEventListener attach(FluxSink<String> sink) {
        this.sink = sink;
        return this;
    }

    @Override
    public void onToolStart(String toolName, String argsJson) {
        emit(encoder.toolStart(toolName, argsJson));
    }

    @Override
    public void onToolEnd(String toolName, AgentToolResult result) {
        emit(encoder.toolEnd(toolName, result));
    }

    @Override
    public void onTextDelta(String delta) {
        if (delta != null && !delta.isEmpty()) {
            emit(encoder.textDelta(delta));
        }
    }

    @Override
    public void onError(String errorMsg) {
        emit(encoder.error(errorMsg));
    }

    /** 队列模式：投递结束标记（实时模式由调用方 complete sink） */
    public void finish() {
        String poison = POISON;
        if (sink != null) {
            return; // 实时模式无需毒丸
        }
        queue.add(poison);
    }

    /** 消费并移除队首事件（队列模式；POISON 以字符串返回） */
    public String poll() {
        return queue.poll();
    }

    private void emit(String event) {
        FluxSink<String> current = sink;
        if (current != null) {
            current.next(event);
        } else {
            queue.add(event);
        }
    }
}
