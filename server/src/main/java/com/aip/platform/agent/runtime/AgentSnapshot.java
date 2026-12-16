package com.aip.platform.agent.runtime;

import com.aip.platform.agent.entity.AgentDefinition;
import lombok.Data;

import java.util.List;

/**
 * 智能体运行时快照（D6：运行时只读快照字段，不读草稿）
 *
 * <p>由 {@link #from(AgentDefinition)} 从 SnapshotResolver 解析出的发布快照构建；
 * {@code AgentRuntime} / 两种 ModeRunner 只依赖本对象，不触碰 Mapper。</p>
 */
@Data
public class AgentSnapshot {

    private Long agentId;
    private Long modelId;
    private String systemPrompt;
    private String prologue;
    private Double temperature;
    private Integer maxTokens;
    /** 工具绑定 JSON：{@code [toolId]} / {@code [{type,refId}]} / 旧版 {@code ["toolCode"]} */
    private String toolsJson;
    private String knowledgeIds;
    private List<Long> skillIds;
    /** 会话变量定义 JSON */
    private String variablesJson;
    /** chat / workflow */
    private String mode;
    private Long workflowId;

    public static AgentSnapshot from(AgentDefinition agent) {
        AgentSnapshot snapshot = new AgentSnapshot();
        snapshot.setAgentId(agent.getAgentId());
        snapshot.setModelId(agent.getModelId());
        snapshot.setSystemPrompt(agent.getSystemPrompt());
        snapshot.setPrologue(agent.getPrologue());
        snapshot.setTemperature(agent.getTemperature());
        snapshot.setMaxTokens(agent.getMaxTokens());
        snapshot.setToolsJson(agent.getToolsJson());
        snapshot.setKnowledgeIds(agent.getKnowledgeIds());
        snapshot.setSkillIds(agent.getSkillIds());
        snapshot.setVariablesJson(agent.getVariables());
        snapshot.setMode(agent.getMode());
        snapshot.setWorkflowId(agent.getWorkflowId());
        return snapshot;
    }

    public boolean isWorkflowMode() {
        return AgentDefinition.MODE_WORKFLOW.equals(mode);
    }
}
