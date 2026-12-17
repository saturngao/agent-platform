package com.aip.platform.workflow.engine.executor;

import cn.hutool.core.util.StrUtil;
import com.aip.platform.agent.entity.AgentDefinition;
import com.aip.platform.common.BusinessException;
import com.aip.platform.common.Constants;
import com.aip.platform.knowledge.service.IKnowledgeSearchService;
import com.aip.platform.llm.client.LlmClient;
import com.aip.platform.llm.client.LlmMessage;
import com.aip.platform.llm.client.LlmResponse;
import com.aip.platform.llm.entity.LlmModel;
import com.aip.platform.skill.service.ISkillService;
import com.aip.platform.workflow.dto.GraphNode;
import com.aip.platform.workflow.engine.NodeData;
import com.aip.platform.workflow.engine.NodeExecutor;
import com.aip.platform.workflow.engine.NodeType;
import com.aip.platform.workflow.engine.WorkflowContext;
import com.aip.platform.workflow.snapshot.SnapshotResolver;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 智能体节点执行器（4.8，node-library spec: Agent node loads agent definition）
 *
 * <p>data 约定：{@code agentId}（必填，指向已发布智能体）、{@code input}（输入内容，支持变量渲染）、
 * {@code outputVar}。按 agentId 经 {@link SnapshotResolver} 解析发布快照，以智能体自己的
 * 模型/系统提示词/技能/知识库执行一次对话（无会话历史），输出回复内容。</p>
 *
 * <p>未配 agentId → 节点失败并提示；智能体未发布/已下线 → 快照解析直接失败。</p>
 */
@Slf4j
@Component
public class AgentExecutor implements NodeExecutor {

    /** 知识库注入上限（与 AgentServiceImpl 对话保持一致） */
    private static final int KNOWLEDGE_MAX_CHARS = 4000;

    private final SnapshotResolver snapshotResolver;
    private final LlmClient llmClient;
    private final ISkillService skillService;
    private final IKnowledgeSearchService knowledgeSearch;

    public AgentExecutor(SnapshotResolver snapshotResolver,
                         LlmClient llmClient,
                         ISkillService skillService,
                         IKnowledgeSearchService knowledgeSearch) {
        this.snapshotResolver = snapshotResolver;
        this.llmClient = llmClient;
        this.skillService = skillService;
        this.knowledgeSearch = knowledgeSearch;
    }

    @Override
    public String getType() {
        return NodeType.AGENT.getCode();
    }

    @Override
    public void execute(GraphNode node, WorkflowContext context) {
        Map<String, Object> data = NodeData.of(node);
        Long agentId = NodeData.toLong(data.get("agentId"));
        if (agentId == null) {
            throw new BusinessException("智能体节点[" + node.getName() + "]未选择智能体（agentId）");
        }

        // 4.8：解析发布快照（未发布/已下线 → BusinessException → 节点失败）
        AgentDefinition agent = snapshotResolver.resolveAgent(agentId, false);

        String input = context.render(NodeData.str(data.get("input")));
        if (StrUtil.isBlank(input)) {
            input = NodeData.str(data.get("userPrompt"));
        }
        if (StrUtil.isBlank(input)) {
            throw new BusinessException("智能体节点[" + node.getName() + "]未配置 input（输入内容）");
        }

        // 模型与调用参数（智能体配置优先，模型配置兜底）
        LlmModel model = llmClient.getOrLoadModel(agent.getModelId());
        Double temperature = agent.getTemperature() != null ? agent.getTemperature() : model.getTemperature();
        Integer maxTokens = agent.getMaxTokens() != null ? agent.getMaxTokens() : model.getMaxTokens();

        // 消息组装：系统提示词（含技能）+ 知识库检索 + 输入
        List<LlmMessage> messages = new ArrayList<>();
        String systemPrompt = buildSystemPrompt(agent);
        if (StrUtil.isNotBlank(systemPrompt)) {
            messages.add(LlmMessage.system(systemPrompt));
        }
        String knowledgeCtx = buildKnowledgeContext(agent, input);
        if (StrUtil.isNotBlank(knowledgeCtx)) {
            messages.add(LlmMessage.system(knowledgeCtx));
        }
        messages.add(LlmMessage.user(input));

        Long instanceId = context.getInstance() == null ? null : context.getInstance().getInstanceId();
        LlmResponse response = llmClient.chat(model, messages, temperature, maxTokens,
                Constants.BizType.AGENT, agentId.toString());
        if (response == null || !response.isSuccess()) {
            String reason = response == null ? "无响应" : response.getErrorMsg();
            throw new BusinessException("智能体节点[" + node.getName() + "]调用智能体["
                    + agent.getAgentName() + "]失败：" + reason);
        }

        context.addTokens(response.getTotalTokens());
        context.setLastModelId(model.getModelId());
        context.setNodeOutput(node, response.getContent());
        log.debug("智能体节点[{}]完成，agentId={} tokens={}", node.getName(), agentId,
                response.getTotalTokens());
    }

    /** 系统提示词 + 快照技能正文（技能加载失败不中断流程） */
    private String buildSystemPrompt(AgentDefinition agent) {
        String systemPrompt = StrUtil.isNotBlank(agent.getSystemPrompt())
                ? agent.getSystemPrompt()
                : "你是" + agent.getAgentName() + "，请根据用户输入完成任务。";
        try {
            List<Long> skillIds = agent.getSkillIds();
            String skillPrompt;
            if (skillIds != null) {
                skillPrompt = skillService.buildSkillPromptByIds(skillIds);
            } else {
                skillPrompt = skillService.buildSkillPrompt(
                        com.aip.platform.skill.entity.SkillBinding.BizType.AGENT, agent.getAgentId());
            }
            if (StrUtil.isNotBlank(skillPrompt)) {
                systemPrompt = systemPrompt + skillPrompt;
            }
        } catch (Exception e) {
            log.warn("加载智能体技能失败 agentId={}: {}", agent.getAgentId(), e.getMessage());
        }
        return systemPrompt;
    }

    /** 知识库检索增强（失败降级为空，不阻断节点） */
    private String buildKnowledgeContext(AgentDefinition agent, String query) {
        List<Long> baseIds = parseIdList(agent.getKnowledgeIds());
        if (baseIds.isEmpty() || StrUtil.isBlank(query)) {
            return null;
        }
        try {
            String ctx = knowledgeSearch.buildContext(baseIds, query, null, KNOWLEDGE_MAX_CHARS);
            if (StrUtil.isBlank(ctx)) {
                return null;
            }
            return "以下是知识库（用户上传的文档）中与本次提问最相关的内容，"
                    + "请优先依据这些资料作答：\n\n"
                    + "----- 知识库资料开始 -----\n" + ctx + "\n----- 知识库资料结束 -----";
        } catch (Exception e) {
            log.warn("智能体节点知识检索失败 agentId={}：{}", agent.getAgentId(), e.getMessage());
            return null;
        }
    }

    /** 解析 "1,2" / "[1,2]" 形式的 ID 列表 */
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
}
