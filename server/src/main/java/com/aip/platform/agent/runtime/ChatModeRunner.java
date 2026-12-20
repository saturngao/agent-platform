package com.aip.platform.agent.runtime;

import cn.hutool.core.util.StrUtil;
import com.aip.platform.agent.dto.AgentReplyDTO;
import com.aip.platform.agent.entity.AgentConversation;
import com.aip.platform.agent.entity.AgentMessage;
import com.aip.platform.agent.mapper.AgentConversationMapper;
import com.aip.platform.agent.mapper.AgentMessageMapper;
import com.aip.platform.llm.client.LlmMessage;
import com.aip.platform.llm.client.LlmResponse;
import com.aip.platform.llm.entity.LlmModel;
import com.aip.platform.tools.core.ToolHandle;
import com.aip.platform.tools.core.ToolRegistry;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * chat 模式 Runner（7.4，orchestration spec: Chat mode agentic loop）
 *
 * <p>组装系统提示词（技能 + 知识检索注入 + 会话变量渲染）→ 选择策略
 * （{@code support_tool=1} 走 Native，否则 Prompt 降级）→ {@link AgentRuntime}
 * 循环 → 持久化助手消息（含 {@code tool_calls_json}/{@code tool_results_json}）
 * → 会话变量回写。无工具绑定时行为与单次调用一致（spec: No tool needed）。</p>
 *
 * <p>流式入口 {@link #runStream}（7.7）：事件由 {@link StreamEventListener}
 * 队列暂存，持久化复用 {@link #run} 的保存链路。</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ChatModeRunner {

    private static final int HISTORY_LIMIT = 20;
    private static final String DEFAULT_SYSTEM_PROMPT = "你是一个乐于助人的 AI 助手";
    private static final int KNOWLEDGE_MAX_CHARS = 6000;
    private static final int ERROR_MSG_MAX_LEN = 1000;

    private final AgentMessageMapper messageMapper;
    private final AgentConversationMapper conversationMapper;
    private final ToolRegistry toolRegistry;
    private final com.aip.platform.llm.client.LlmClient llmClient;
    private final ObjectMapper objectMapper;

    /** 技能提示词构建（快照技能ID列表） */
    private final com.aip.platform.skill.service.ISkillService skillService;
    /** 知识检索 */
    private final com.aip.platform.knowledge.service.IKnowledgeSearchService knowledgeSearch;
    private final AgentRuntime agentRuntime;
    private final NativeToolCallStrategy nativeStrategy;
    private final PromptToolCallStrategy promptStrategy;
    /** 轮数上限（与旧 callModelWithTools 配置一致） */
    @org.springframework.beans.factory.annotation.Value("${platform.skill.python.max-tool-rounds:3}")
    private int maxToolRounds;

    /**
     * 运行 chat 模式一轮对话
     *
     * @param snapshot 智能体发布快照
     * @param model 已加载模型
     * @param conv 会话实体（新建或既有）
     * @param userMessage 用户消息（已落库）
     * @param state 会话状态（变量）
     * @param listener 事件回调（同步传 null）
     * @return 回复 DTO（失败时 success=false 且消息已落库）
     */
    public AgentReplyDTO run(AgentSnapshot snapshot, LlmModel model, AgentConversation conv,
                             String userMessage, ConversationState state,
                             AgentEventListener listener) {
        long start = System.currentTimeMillis();
        Long convId = conv.getConvId();

        // 1. 组装消息（系统提示词 + 知识检索 + 历史 + 用户消息）
        List<LlmMessage> messages = buildMessages(snapshot, convId, userMessage, state);

        // 2. 解析工具绑定（停用/失效项已过滤）
        List<ToolHandle> tools = toolRegistry.resolveForAgent(
                snapshot.getToolsJson(), snapshot.getAgentId());

        // 3. 按模型能力选策略（spec: Unflagged model uses fallback）
        ToolCallStrategy strategy = chooseStrategy(model);

        // 4. 循环
        AgentRunResult result = agentRuntime.run(snapshot, model, messages, tools, strategy, listener);

        // 5. 持久化与回写
        if (result.isSuccess()) {
            return saveSuccessReply(convId, result, state);
        }
        saveFailedReply(convId, result, model, start);
        AgentReplyDTO dto = new AgentReplyDTO();
        dto.setConversationId(convId);
        dto.setSuccess(Boolean.FALSE);
        dto.setErrorMsg(result.getErrorMsg());
        return dto;
    }

    /** 策略选择：support_tool=1 → native；否则提示词降级 */
    ToolCallStrategy chooseStrategy(LlmModel model) {
        boolean nativeMode = model != null && model.getSupportTool() != null
                && model.getSupportTool() == 1;
        return nativeMode ? nativeStrategy : promptStrategy;
    }

    /**
     * 流式运行 chat 模式一轮（7.7，spec: Streaming reply）
     *
     * <p>事件经 {@code StreamEventListener} 队列暂存，调用方用 Flux 消费推送；
     * 工具阶段推 tool_start/tool_end，最终答案阶段推 text_delta。持久化与
     * 变量回写同 {@link #run}（复用保存逻辑，完整答案由 Runtime 聚合）。</p>
     *
     * @return DTO（失败时 success=false，消息已落库；事件队列由调用方收口）
     */
    public AgentReplyDTO runStream(AgentSnapshot snapshot, LlmModel model, AgentConversation conv,
                                   String userMessage, ConversationState state,
                                   StreamEventListener listener) {
        long start = System.currentTimeMillis();
        Long convId = conv.getConvId();

        List<LlmMessage> messages = buildMessages(snapshot, convId, userMessage, state);
        List<ToolHandle> tools = toolRegistry.resolveForAgent(
                snapshot.getToolsJson(), snapshot.getAgentId());
        ToolCallStrategy strategy = chooseStrategy(model);

        AgentRunResult result = agentRuntime.runStream(snapshot, model, messages,
                tools, strategy, listener);

        if (result.isSuccess()) {
            return saveSuccessReply(convId, result, state);
        }
        saveFailedReply(convId, result, model, start);
        AgentReplyDTO dto = new AgentReplyDTO();
        dto.setConversationId(convId);
        dto.setSuccess(Boolean.FALSE);
        dto.setErrorMsg(result.getErrorMsg());
        return dto;
    }

    /** 组装消息列表（系统提示词含技能正文；知识检索注入；会话变量渲染用户消息） */
    private List<LlmMessage> buildMessages(AgentSnapshot snapshot, Long convId,
                                           String userMessage, ConversationState state) {
        List<LlmMessage> messages = new ArrayList<>();
        String systemPrompt = StrUtil.isNotBlank(snapshot.getSystemPrompt())
                ? snapshot.getSystemPrompt() : DEFAULT_SYSTEM_PROMPT;
        // 技能正文注入（快照技能列表）
        try {
            String skillPrompt = snapshot.getSkillIds() == null
                    ? skillService.buildSkillPrompt(
                            com.aip.platform.skill.entity.SkillBinding.BizType.AGENT, snapshot.getAgentId())
                    : skillService.buildSkillPromptByIds(snapshot.getSkillIds());
            if (StrUtil.isNotBlank(skillPrompt)) {
                systemPrompt = systemPrompt + skillPrompt;
            }
        } catch (Exception e) {
            log.warn("加载智能体技能失败 agentId={}: {}", snapshot.getAgentId(), e.getMessage());
        }
        messages.add(LlmMessage.system(systemPrompt));

        // 知识检索注入（增强环节，失败降级为空）
        String knowledgeCtx = buildKnowledgeContext(snapshot, userMessage);
        if (StrUtil.isNotBlank(knowledgeCtx)) {
            messages.add(LlmMessage.system(knowledgeCtx));
        }

        // 历史消息（含技能对话上下文）
        List<AgentMessage> history = messageMapper.selectLatestMessages(convId, HISTORY_LIMIT);
        if (history != null) {
            for (AgentMessage item : history) {
                if (StrUtil.isBlank(item.getContent())) {
                    continue;
                }
                if (AgentMessage.ROLE_ASSISTANT.equals(item.getRole())) {
                    messages.add(LlmMessage.assistant(item.getContent()));
                } else if (!AgentMessage.ROLE_SYSTEM.equals(item.getRole())) {
                    messages.add(LlmMessage.user(item.getContent()));
                }
            }
        }
        return messages;
    }

    /** 知识库检索注入（spec: Knowledge retrieval in chat） */
    private String buildKnowledgeContext(AgentSnapshot snapshot, String userQuery) {
        List<Long> baseIds = parseIdList(snapshot.getKnowledgeIds());
        if (baseIds.isEmpty() || StrUtil.isBlank(userQuery)) {
            return null;
        }
        try {
            String ctx = knowledgeSearch.buildContext(baseIds, userQuery, null, KNOWLEDGE_MAX_CHARS);
            if (StrUtil.isBlank(ctx)) {
                return null;
            }
            return "以下是知识库（用户上传的文档）中与本次提问最相关的内容，"
                    + "请优先依据这些资料作答；资料未覆盖的部分可以结合通用知识，"
                    + "但要说明这是通用知识而非文档内容。\n\n"
                    + "----- 知识库资料开始 -----\n" + ctx + "\n----- 知识库资料结束 -----";
        } catch (Exception e) {
            log.warn("知识库检索失败 agentId={}：{}", snapshot.getAgentId(), e.getMessage());
            return null;
        }
    }

    private List<Long> parseIdList(String raw) {
        if (StrUtil.isBlank(raw)) {
            return List.of();
        }
        String s = raw.trim().replaceAll("[\\[\\]\"']", "");
        List<Long> ids = new ArrayList<>();
        for (String part : s.split("[,，\\s]+")) {
            String t = part.trim();
            if (t.isEmpty()) {
                continue;
            }
            try {
                long v = Long.parseLong(t);
                if (v > 0) {
                    ids.add(v);
                }
            } catch (NumberFormatException ignored) {
                // 忽略非法项
            }
        }
        return ids;
    }

    /** 成功回复落库（含工具调用记录）+ 会话变量回写 */
    private AgentReplyDTO saveSuccessReply(Long convId, AgentRunResult result, ConversationState state) {
        AgentMessage reply = new AgentMessage();
        reply.setConvId(convId);
        reply.setRole(AgentMessage.ROLE_ASSISTANT);
        reply.setContent(result.getAnswer() == null ? "" : result.getAnswer());
        reply.setToolCallsJson(writeToolCalls(result));
        reply.setToolResultsJson(writeToolResults(result));
        reply.setTokens(result.getTotalTokens());
        reply.setModelName(result.getModelName());
        reply.setCostMs(result.getCostMs());
        reply.setStatus(AgentMessage.STATUS_NORMAL);
        reply.setCreateTime(LocalDateTime.now());
        messageMapper.insert(reply);
        incrMessageCount(convId);
        // 会话变量回写（工作流 conv.inputs 透传 / 运行时写入）
        if (state != null && !state.isEmpty()) {
            try {
                AgentConversation patch = new AgentConversation();
                patch.setConvId(convId);
                patch.setVariablesJson(state.toJson());
                patch.setUpdateTime(LocalDateTime.now());
                conversationMapper.updateById(patch);
            } catch (Exception e) {
                log.warn("会话变量回写失败 convId={}：{}", convId, e.getMessage());
            }
        }

        AgentReplyDTO dto = new AgentReplyDTO();
        dto.setConversationId(convId);
        dto.setMessageId(reply.getMsgId());
        dto.setContent(reply.getContent());
        dto.setModelName(reply.getModelName());
        dto.setTokens(reply.getTokens());
        dto.setCostMs(reply.getCostMs());
        dto.setSuccess(Boolean.TRUE);
        return dto;
    }

    /** 失败回复落库 */
    private void saveFailedReply(Long convId, AgentRunResult result, LlmModel model, long startMs) {
        try {
            AgentMessage msg = new AgentMessage();
            msg.setConvId(convId);
            msg.setRole(AgentMessage.ROLE_ASSISTANT);
            msg.setContent("");
            msg.setStatus(AgentMessage.STATUS_FAIL);
            msg.setErrorMsg(truncate(result.getErrorMsg(), ERROR_MSG_MAX_LEN));
            msg.setModelName(model == null ? result.getModelName() : model.getModelName());
            msg.setTokens(0);
            msg.setCostMs((int) Math.max(0, System.currentTimeMillis() - startMs));
            msg.setCreateTime(LocalDateTime.now());
            messageMapper.insert(msg);
            incrMessageCount(convId);
        } catch (Exception e) {
            log.warn("记录失败消息异常 convId={}: {}", convId, e.getMessage());
        }
    }

    /** tool_calls_json：[{name, args, costMs}]（spec: Message records show tool calls） */
    private String writeToolCalls(AgentRunResult result) {
        if (result.getToolRecords().isEmpty()) {
            return null;
        }
        try {
            List<Map<String, Object>> calls = new ArrayList<>();
            for (AgentRunResult.AgentToolRecord record : result.getToolRecords()) {
                calls.add(new java.util.LinkedHashMap<>(Map.of(
                        "name", record.getName(),
                        "args", record.getArgsJson() == null ? "{}" : record.getArgsJson(),
                        "costMs", record.getCostMs())));
            }
            return objectMapper.writeValueAsString(calls);
        } catch (Exception e) {
            return null;
        }
    }

    /** tool_results_json：[{name, success, result/errorMsg, truncated}] */
    private String writeToolResults(AgentRunResult result) {
        if (result.getToolRecords().isEmpty()) {
            return null;
        }
        try {
            List<Map<String, Object>> results = new ArrayList<>();
            for (AgentRunResult.AgentToolRecord record : result.getToolRecords()) {
                Map<String, Object> item = new java.util.LinkedHashMap<>();
                item.put("name", record.getName());
                item.put("success", record.isSuccess());
                if (record.isSuccess()) {
                    item.put("result", record.getResultJson());
                } else {
                    item.put("errorMsg", record.getErrorMsg());
                }
                results.add(item);
            }
            return objectMapper.writeValueAsString(results);
        } catch (Exception e) {
            return null;
        }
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
