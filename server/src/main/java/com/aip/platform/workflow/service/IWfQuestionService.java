package com.aip.platform.workflow.service;

import com.aip.platform.workflow.entity.WfInstance;
import com.aip.platform.workflow.entity.WfQuestion;

import java.util.List;

/**
 * 工作流人工介入服务（4.6）
 */
public interface IWfQuestionService {

    /**
     * 回复问题并恢复实例执行
     *
     * @param questionId 问题ID
     * @param answer     回复内容
     * @return 继续执行后的实例（终态 SUCCESS/FAILED/WAITING）
     * @throws com.aip.platform.common.BusinessException 问题不存在 / 非 PENDING 状态（重复回复）
     */
    WfInstance answer(Long questionId, String answer);

    /** 按实例取问题列表（新→旧，问题面板展示） */
    List<WfQuestion> selectByInstanceId(Long instanceId);

    /** 取实例最新待回复问题（无 PENDING 返回 null；工作流模式智能体优先恢复用） */
    WfQuestion selectLatestPending(Long instanceId);
}
