package com.aip.platform.workflow.engine;

import com.aip.platform.workflow.entity.WfNodeRun;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 工作流执行事件（事件流推送单元）
 *
 * <p>调度器在节点开始/完成/失败与实例结束时发布；SSE 端点把事件序列化为 JSON 推送。</p>
 */
@Data
public class WorkflowEvent {

    /** 事件类型 */
    public static final String TYPE_NODE_START = "node_start";
    public static final String TYPE_NODE_END = "node_end";
    public static final String TYPE_NODE_FAILED = "node_failed";
    public static final String TYPE_NODE_SKIPPED = "node_skipped";
    public static final String TYPE_INSTANCE_END = "instance_end";

    private String type;

    /** 实例ID */
    private Long instanceId;

    /** 节点ID（节点事件才有） */
    private String nodeId;

    /** 节点名称 */
    private String nodeName;

    /** 节点类型 */
    private String nodeType;

    /** 执行顺序 */
    private Integer seqNo;

    /** 循环迭代号（循环节点体内执行时） */
    private Integer iteration;

    /** 节点状态（node_end/node_failed 时为 SUCCESS/FAILED/SKIPPED） */
    private String status;

    /** 实例最终状态（instance_end 事件才有） */
    private String finalStatus;

    /** 失败原因 */
    private String errorMsg;

    /** 发生时间 */
    private LocalDateTime time;

    public static WorkflowEvent of(String type, Long instanceId) {
        WorkflowEvent event = new WorkflowEvent();
        event.setType(type);
        event.setInstanceId(instanceId);
        event.setTime(LocalDateTime.now());
        return event;
    }

    public static WorkflowEvent node(String type, Long instanceId, WfNodeRun run) {
        WorkflowEvent event = of(type, instanceId);
        event.setNodeId(run.getNodeId());
        event.setNodeName(run.getNodeName());
        event.setNodeType(run.getNodeType());
        event.setSeqNo(run.getSeqNo());
        event.setIteration(run.getIteration());
        event.setStatus(run.getStatus());
        event.setErrorMsg(run.getErrorMsg());
        return event;
    }
}
