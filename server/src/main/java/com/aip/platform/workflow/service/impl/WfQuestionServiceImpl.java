package com.aip.platform.workflow.service.impl;

import com.aip.platform.common.BusinessException;
import com.aip.platform.common.SecurityUtils;
import com.aip.platform.workflow.engine.WorkflowEngine;
import com.aip.platform.workflow.entity.WfInstance;
import com.aip.platform.workflow.entity.WfQuestion;
import com.aip.platform.workflow.mapper.WfQuestionMapper;
import com.aip.platform.workflow.service.IWfQuestionService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 工作流人工介入服务（4.6，node-library spec: Question node pauses for human input）
 *
 * <p>answer()：校验问题 PENDING → 置 ANSWERED → workflowEngine.resumeInstance 续跑至终态。
 * 恢复在调用线程同步完成（与 run() 同语义，失败消化为实例状态不外抛）。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class WfQuestionServiceImpl implements IWfQuestionService {

    private final WfQuestionMapper questionMapper;
    private final WorkflowEngine workflowEngine;

    @Override
    public WfInstance answer(Long questionId, String answer) {
        if (answer == null || answer.isBlank()) {
            throw new BusinessException("回复内容不能为空");
        }
        WfQuestion question = questionMapper.selectById(questionId);
        if (question == null) {
            throw new BusinessException("问题不存在，questionId=" + questionId);
        }
        if (!WfQuestion.STATUS_PENDING.equals(question.getStatus())) {
            throw new BusinessException("该问题已处理（状态=" + question.getStatus() + "），不可重复回复");
        }

        // 先落 ANSWERED（同事务外先置位：恢复失败时问题也不会被重复回复，现场保留在实例状态里）
        question.setAnswer(answer);
        question.setAnswerBy(SecurityUtils.getUsername());
        question.setAnswerTime(LocalDateTime.now());
        question.setStatus(WfQuestion.STATUS_ANSWERED);
        questionMapper.updateById(question);

        WfInstance instance = workflowEngine.resumeInstance(question.getInstanceId(),
                question.getNodeId(), answer);
        if (instance == null) {
            throw new BusinessException("实例不在等待状态或调度器已失效（instanceId="
                    + question.getInstanceId() + "），无法恢复执行");
        }
        log.info("人工回复完成 questionId={} instanceId={} 终态={}",
                questionId, instance.getInstanceId(), instance.getStatus());
        return instance;
    }

    @Override
    public List<WfQuestion> selectByInstanceId(Long instanceId) {
        return questionMapper.selectByInstanceId(instanceId);
    }

    @Override
    public WfQuestion selectLatestPending(Long instanceId) {
        return questionMapper.selectLatestPending(instanceId);
    }
}
