package com.aip.platform.workflow.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 工作流人工介入问题（对应表 wf_question）
 *
 * <p>question 节点执行时写入一条 PENDING 记录并暂停实例（WAITING），
 * 人工回复后流程从该节点继续。</p>
 */
@Data
@TableName("wf_question")
public class WfQuestion implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 状态：待回复 */
    public static final String STATUS_PENDING = "PENDING";
    /** 状态：已回复 */
    public static final String STATUS_ANSWERED = "ANSWERED";
    /** 状态：已取消（实例失败/停止时） */
    public static final String STATUS_CANCELLED = "CANCELLED";

    @TableId(value = "question_id", type = IdType.AUTO)
    private Long questionId;

    /** 实例ID */
    private Long instanceId;

    /** 人工介入节点ID */
    private String nodeId;

    /** 问题内容（渲染后） */
    private String question;

    /** 人工回复内容 */
    private String answer;

    /** PENDING / ANSWERED / CANCELLED */
    private String status;

    private LocalDateTime createTime;

    private LocalDateTime answerTime;

    /** 回复人 */
    private String answerBy;
}
