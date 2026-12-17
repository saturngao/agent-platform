package com.aip.platform.workflow.engine;

import lombok.Getter;

/**
 * 人工介入暂停信号（question 节点专用，4.6）
 *
 * <p>QuestionExecutor 写入 wf_question（PENDING）并置实例 WAITING 后抛出本异常。
 * 它不是执行失败：GraphScheduler 捕获后挂起调度循环（不判不可达、不抛错），
 * 等待人工回复经 {@code WfQuestionService.answer()} → {@code scheduler.resume()} 恢复。</p>
 */
@Getter
public class QuestionPendingException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /** 待回复的问题ID */
    private final Long questionId;

    /** 暂停的节点ID（恢复时重新入队） */
    private final String nodeId;

    public QuestionPendingException(Long questionId, String nodeId) {
        super("人工介入暂停，questionId=" + questionId);
        this.questionId = questionId;
        this.nodeId = nodeId;
    }
}
