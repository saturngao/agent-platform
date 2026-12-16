package com.aip.platform.agent.runtime;

import cn.hutool.core.util.StrUtil;
import com.aip.platform.agent.dto.AgentReplyDTO;
import com.aip.platform.agent.entity.AgentConversation;
import com.aip.platform.agent.entity.AgentMessage;
import com.aip.platform.agent.mapper.AgentConversationMapper;
import com.aip.platform.agent.mapper.AgentMessageMapper;
import com.aip.platform.workflow.engine.WorkflowEngine;
import com.aip.platform.workflow.entity.WfInstance;
import com.aip.platform.workflow.entity.WfQuestion;
import com.aip.platform.workflow.mapper.WfInstanceMapper;
import com.aip.platform.workflow.mapper.WfQuestionMapper;
import com.aip.platform.workflow.snapshot.SnapshotResolver;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * workflow 模式 Runner（7.5，orchestration spec: Workflow mode execution）
 *
 * <p>把每条用户消息作为入参运行关联工作流最新发布快照，回复为工作流输出。
 * 人工介入：实例 WAITING 时把节点问题作为助手消息返回；下一条用户消息到来时
 * 若存在未回复问题，先回复它并恢复实例，而不是启动新运行（design D6）。</p>
 *
 * <p>会话与实例的关联：{@code wf_instance.biz_no = "agent:" + convId}；
 * 会话变量随入参透传（{@code conv.inputs.xxx} 命名空间，7.5 工作流模式运行时透传）。</p>
 */
@Slf4j
@Component
public class WorkflowModeRunner {

    private static final int ERROR_MSG_MAX_LEN = 1000;

    private final SnapshotResolver snapshotResolver;
    private final ObjectProvider<WorkflowEngine> engineProvider;
    private final WfInstanceMapper instanceMapper;
    private final WfQuestionMapper questionMapper;
    private final AgentMessageMapper messageMapper;
    private final AgentConversationMapper conversationMapper;
    private final ObjectMapper objectMapper;

    public WorkflowModeRunner(SnapshotResolver snapshotResolver,
                               ObjectProvider<WorkflowEngine> engineProvider,
                               WfInstanceMapper instanceMapper,
                               WfQuestionMapper questionMapper,
                               AgentMessageMapper messageMapper,
                               AgentConversationMapper conversationMapper,
                               ObjectMapper objectMapper) {
        this.snapshotResolver = snapshotResolver;
        this.engineProvider = engineProvider;
        this.instanceMapper = instanceMapper;
        this.questionMapper = questionMapper;
        this.messageMapper = messageMapper;
        this.conversationMapper = conversationMapper;
        this.objectMapper = objectMapper;
    }

    /**
     * 运行 workflow 模式一轮
     *
     * @param snapshot 智能体发布快照（workflowId 必填）
     * @param conv 会话实体
     * @param userMessage 用户消息（已落库）
     * @param state 会话状态（变量，随入参透传）
     * @return 回复 DTO（失败时消息已落库，success=false）
     */
    public AgentReplyDTO run(AgentSnapshot snapshot, AgentConversation conv,
                             String userMessage, ConversationState state) {
        long start = System.currentTimeMillis();
        Long convId = conv.getConvId();

        // 1. 恢复优先：存在未回复问题 → 本条消息作为回复续跑（spec: Workflow pauses for input）
        String bizNo = "agent:" + convId;
        WfInstance waiting = instanceMapper.selectLatestWaitingByBizNo(bizNo);
        if (waiting != null) {
            WfQuestion pending = questionMapper.selectLatestPending(waiting.getInstanceId());
            if (pending != null) {
                return resumeAndWait(snapshot, conv, pending, userMessage, start);
            }
        }

        // 2. 常规运行：用户消息 + 会话变量作为入参（spec: Run workflow per message）
        try {
            com.aip.platform.workflow.entity.WfDefinition wfSnapshot =
                    snapshotResolver.resolveWorkflow(snapshot.getWorkflowId(), false);
            Map<String, Object> params = buildParams(userMessage, state);
            WfInstance instance = engineProvider.getObject()
                    .run(wfSnapshot, params, bizNo, WfInstance.TRIGGER_AGENT_TOOL);
            return replyForInstance(conv, instance, start);
        } catch (Exception e) {
            log.error("workflow 模式智能体运行失败 agentId={} convId={}：{}",
                    snapshot.getAgentId(), convId, e.getMessage());
            return saveFailedReply(convId, e.getMessage(), start);
        }
    }

    /** 恢复等待实例并按终态回复 */
    private AgentReplyDTO resumeAndWait(AgentSnapshot snapshot, AgentConversation conv,
                                        WfQuestion pending, String userMessage, long start) {
        Long convId = conv.getConvId();
        try {
            // 置 ANSWERED + 恢复（与 WfQuestionServiceImpl.answer 同语义，直接操作避免服务依赖环）
            pending.setAnswer(userMessage);
            pending.setAnswerBy(com.aip.platform.common.SecurityUtils.getUsername());
            pending.setAnswerTime(LocalDateTime.now());
            pending.setStatus(WfQuestion.STATUS_ANSWERED);
            questionMapper.updateById(pending);

            WfInstance instance = engineProvider.getObject()
                    .resumeInstance(pending.getInstanceId(), pending.getNodeId(), userMessage);
            if (instance == null) {
                return saveFailedReply(convId, "实例不在等待状态或调度器已失效，无法恢复执行", start);
            }
            return replyForInstance(conv, instance, start);
        } catch (Exception e) {
            log.error("workflow 模式恢复失败 convId={} instanceId={}：{}",
                    convId, pending.getInstanceId(), e.getMessage());
            return saveFailedReply(convId, e.getMessage(), start);
        }
    }

    /** 按实例终态生成回复：WAITING → 问题文本；SUCCESS → 输出；否则失败提示 */
    private AgentReplyDTO replyForInstance(AgentConversation conv, WfInstance instance, long start) {
        Long convId = conv.getConvId();
        if (WfInstance.STATUS_WAITING.equals(instance.getStatus())) {
            // 人工介入：节点问题作为回复（spec: Workflow pauses for input）
            // "❓ " 前缀是对话页识别「问题气泡」的约定标记（11.13，历史消息同样生效）
            WfQuestion question = questionMapper.selectLatestPending(instance.getInstanceId());
            String ask = question == null ? "工作流等待您的输入，请回复继续。" : question.getQuestion();
            return saveReply(convId, "❓ " + ask, extractOutput(instance), start, true);
        }
        if (!WfInstance.STATUS_SUCCESS.equals(instance.getStatus())) {
            // spec: Workflow fails —— 失败提示，消息记录失败状态与错误原因
            return saveFailedReply(convId, StrUtil.nullToDefault(instance.getErrorMsg(), "工作流执行失败"), start);
        }
        return saveReply(convId, extractOutput(instance), extractOutput(instance), start, true);
    }

    /** 入参组装：用户消息 + 会话变量（conv.inputs 命名空间透传） */
    private Map<String, Object> buildParams(String userMessage, ConversationState state) {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("message", StrUtil.nullToEmpty(userMessage));
        params.put("q", StrUtil.nullToEmpty(userMessage)); // 兼容 {{q}} 模板
        if (state != null && !state.isEmpty()) {
            Map<String, Object> inputs = new LinkedHashMap<>();
            // 变量直接平铺为顶层输入，同时挂 conv 命名空间
            for (String name : state.names()) {
                Object value = state.get(name);
                if (value != null) {
                    params.put(name, value);
                }
                inputs.put(name, value);
            }
            params.put("conv", Map.of("inputs", inputs));
        }
        return params;
    }

    /** 输出提取：JSON 输出原样；文本输出原样；空输出返回空串 */
    private String extractOutput(WfInstance instance) {
        String output = instance.getOutputData();
        return StrUtil.nullToEmpty(output);
    }

    /** 成功/等待回复落库 */
    private AgentReplyDTO saveReply(Long convId, String content, String rawOutput,
                                    long start, boolean success) {
        AgentMessage reply = new AgentMessage();
        reply.setConvId(convId);
        reply.setRole(AgentMessage.ROLE_ASSISTANT);
        reply.setContent(content == null ? "" : content);
        reply.setTokens(0);
        reply.setCostMs((int) (System.currentTimeMillis() - start));
        reply.setStatus(AgentMessage.STATUS_NORMAL);
        reply.setCreateTime(LocalDateTime.now());
        messageMapper.insert(reply);
        incrMessageCount(convId);

        AgentReplyDTO dto = new AgentReplyDTO();
        dto.setConversationId(convId);
        dto.setMessageId(reply.getMsgId());
        dto.setContent(reply.getContent());
        dto.setCostMs(reply.getCostMs());
        dto.setSuccess(Boolean.TRUE);
        return dto;
    }

    /** 失败回复落库（spec: Workflow fails） */
    private AgentReplyDTO saveFailedReply(Long convId, String errorMsg, long start) {
        try {
            AgentMessage msg = new AgentMessage();
            msg.setConvId(convId);
            msg.setRole(AgentMessage.ROLE_ASSISTANT);
            msg.setContent("工作流执行失败：" + StrUtil.nullToDefault(errorMsg, "未知错误"));
            msg.setStatus(AgentMessage.STATUS_FAIL);
            msg.setErrorMsg(truncate(errorMsg, ERROR_MSG_MAX_LEN));
            msg.setTokens(0);
            msg.setCostMs((int) (System.currentTimeMillis() - start));
            msg.setCreateTime(LocalDateTime.now());
            messageMapper.insert(msg);
            incrMessageCount(convId);
        } catch (Exception e) {
            log.warn("记录失败消息异常 convId={}: {}", convId, e.getMessage());
        }
        AgentReplyDTO dto = new AgentReplyDTO();
        dto.setConversationId(convId);
        dto.setSuccess(Boolean.FALSE);
        dto.setErrorMsg(errorMsg);
        return dto;
    }

    private void incrMessageCount(Long convId) {
        conversationMapper.update(null, new com.baomidou.mybatisplus.core.conditions.update
                .LambdaUpdateWrapper<AgentConversation>()
                .eq(AgentConversation::getConvId, convId)
                .setSql("message_count = message_count + 2")
                .set(AgentConversation::getUpdateTime, LocalDateTime.now()));
    }

    private String truncate(String text, int max) {
        if (text == null) {
            return null;
        }
        return text.length() <= max ? text : text.substring(0, max);
    }
}
