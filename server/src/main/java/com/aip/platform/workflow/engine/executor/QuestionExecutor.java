package com.aip.platform.workflow.engine.executor;

import cn.hutool.core.util.StrUtil;
import com.aip.platform.common.BusinessException;
import com.aip.platform.workflow.dto.GraphNode;
import com.aip.platform.workflow.engine.NodeData;
import com.aip.platform.workflow.engine.NodeExecutor;
import com.aip.platform.workflow.engine.NodeType;
import com.aip.platform.workflow.engine.QuestionPendingException;
import com.aip.platform.workflow.engine.WorkflowContext;
import com.aip.platform.workflow.entity.WfQuestion;
import com.aip.platform.workflow.mapper.WfQuestionMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * 人工介入节点执行器（4.6，node-library spec: Question node pauses for human input）
 *
 * <p>data 约定：{@code question}（问题内容，支持变量渲染）。</p>
 *
 * <p>执行协议（与 GraphScheduler.resume 配合）：</p>
 * <ol>
 *   <li>首次执行：渲染问题 → 写 wf_question（PENDING）→ 抛 {@link QuestionPendingException}
 *       → 调度器挂起（节点记录 WAITING，实例 WAITING，调度器保持注册）</li>
 *   <li>人工回复：WfQuestionService.answer() 校验 PENDING → 置 ANSWERED →
 *       调度器 resume 把节点重新入队、答案写入 {@code nodeId.answer} 变量与节点输出</li>
 *   <li>第二次执行：读到 {@code nodeId.answer} 非空 → 直接成功返回（输出=回复内容）</li>
 * </ol>
 */
@Slf4j
@Component
public class QuestionExecutor implements NodeExecutor {

    private final WfQuestionMapper questionMapper;

    public QuestionExecutor(WfQuestionMapper questionMapper) {
        this.questionMapper = questionMapper;
    }

    @Override
    public String getType() {
        return NodeType.QUESTION.getCode();
    }

    @Override
    public void execute(GraphNode node, WorkflowContext context) {
        // 第二次执行（人工回复后重新入队）：answer 已写入变量池，直接成功
        Object answered = context.getVariable(node.getId() + ".answer");
        if (answered != null) {
            context.setNodeOutput(node, answered);
            log.debug("人工介入节点[{}]已收到回复，继续执行", node.getName());
            return;
        }

        // 恢复路径兜底：answer 写在节点输出表里（resume 的 setNodeOutput 路径）
        Object fromOutput = context.getNodeOutputs().get(node.getId());
        if (fromOutput != null) {
            context.setNodeOutput(node, fromOutput);
            log.debug("人工介入节点[{}]从输出表读取回复，继续执行", node.getName());
            return;
        }

        Map<String, Object> data = NodeData.of(node);
        String question = context.render(NodeData.str(data.get("question")));
        if (StrUtil.isBlank(question)) {
            throw new BusinessException("人工介入节点[" + node.getName() + "]未配置 question（问题内容）");
        }

        // 首次执行：写 PENDING 问题记录，抛出暂停信号
        WfQuestion record = new WfQuestion();
        record.setInstanceId(context.getInstance() == null ? null : context.getInstance().getInstanceId());
        record.setNodeId(node.getId());
        record.setQuestion(question);
        record.setStatus(WfQuestion.STATUS_PENDING);
        record.setCreateTime(java.time.LocalDateTime.now());
        questionMapper.insert(record);

        log.info("人工介入节点[{}]暂停实例等待回复，questionId={} 问题={}",
                node.getName(), record.getQuestionId(), question);
        throw new QuestionPendingException(record.getQuestionId(), node.getId());
    }
}
