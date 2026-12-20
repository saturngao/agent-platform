package com.aip.platform.workflow.snapshot;

import cn.hutool.core.util.StrUtil;
import com.aip.platform.agent.entity.AgentDefinition;
import com.aip.platform.agent.entity.AgentDefinitionVersion;
import com.aip.platform.agent.mapper.AgentDefinitionMapper;
import com.aip.platform.agent.mapper.AgentDefinitionVersionMapper;
import com.aip.platform.common.BusinessException;
import com.aip.platform.workflow.entity.WfDefinition;
import com.aip.platform.workflow.entity.WfDefinitionVersion;
import com.aip.platform.workflow.mapper.WfDefinitionMapper;
import com.aip.platform.workflow.mapper.WfDefinitionVersionMapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 版本快照解析器（versioning spec / design D4）
 *
 * <p>所有运行入口统一从这里取执行配置：</p>
 * <ul>
 *   <li>{@code draft=false}：读 {@code published_version} 对应的不可变快照，
 *       草稿修改不影响线上行为；从未发布或已下线的对象直接拒绝。</li>
 *   <li>{@code draft=true}：读主表草稿（仅限设计器试运行）。</li>
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SnapshotResolver {

    private final WfDefinitionMapper definitionMapper;
    private final WfDefinitionVersionMapper definitionVersionMapper;
    private final AgentDefinitionMapper agentMapper;
    private final AgentDefinitionVersionMapper agentVersionMapper;
    private final ObjectMapper objectMapper;

    // ============================ 工作流 ============================

    /**
     * 解析工作流执行配置
     *
     * @param defId 定义ID
     * @param draft true=设计器试运行读草稿；false=正式运行读已发布快照
     * @return 可执行的定义（draft=false 时 graph_json/input_schema/技能列表来自快照）
     */
    public WfDefinition resolveWorkflow(Long defId, boolean draft) {
        if (defId == null) {
            throw new BusinessException("流程定义ID不能为空");
        }
        WfDefinition def = definitionMapper.selectById(defId);
        if (def == null) {
            throw new BusinessException("流程定义不存在，defId=" + defId);
        }
        if (draft) {
            // 试运行：当前草稿即真相（快照字段不参与）
            return def;
        }
        checkNotOffline(def);
        // published_version：null=从未发布，0=已下线（保留快照），>0=指向线上快照
        if (def.getPublishedVersion() == null || def.getPublishedVersion() <= 0) {
            throw new BusinessException("工作流[" + def.getDefName() + "]未发布，无法运行");
        }
        WfDefinitionVersion snap = selectWorkflowSnapshot(defId, def.getPublishedVersion());
        if (snap == null) {
            throw new BusinessException("工作流[" + def.getDefName() + "]的版本快照缺失（version="
                    + def.getPublishedVersion() + "），请重新发布后再运行");
        }
        // 返回副本（MyBatis 一级缓存可能复用实体对象，直接改写会污染草稿语义）
        WfDefinition resolved = copyWorkflow(def);
        resolved.setGraphJson(snap.getGraphJson());
        resolved.setGraph(null);
        resolved.setInputSchema(snap.getInputSchema());
        resolved.setSkillIds(parseSkillIds(snap.getSkillIdsJson()));
        return resolved;
    }

    /** 工作流定义浅拷贝（快照解析返回独立副本，避免改写缓存实体） */
    private WfDefinition copyWorkflow(WfDefinition src) {
        WfDefinition copy = new WfDefinition();
        copy.setDefId(src.getDefId());
        copy.setDefCode(src.getDefCode());
        copy.setDefName(src.getDefName());
        copy.setCategory(src.getCategory());
        copy.setIcon(src.getIcon());
        copy.setDescription(src.getDescription());
        copy.setGraphJson(src.getGraphJson());
        copy.setInputSchema(src.getInputSchema());
        copy.setVersion(src.getVersion());
        copy.setStatus(src.getStatus());
        copy.setPublished(src.getPublished());
        copy.setPublishedVersion(src.getPublishedVersion());
        copy.setDeptId(src.getDeptId());
        return copy;
    }

    /** 按版本号取工作流快照（不存在返回 null，不抛异常，供版本历史接口使用） */
    public WfDefinitionVersion selectWorkflowSnapshot(Long defId, Integer version) {
        if (defId == null || version == null) {
            return null;
        }
        return definitionVersionMapper.selectOne(new LambdaQueryWrapper<WfDefinitionVersion>()
                .eq(WfDefinitionVersion::getDefId, defId)
                .eq(WfDefinitionVersion::getVersion, version));
    }

    // ============================ 智能体 ============================

    /**
     * 解析智能体执行配置
     *
     * @param agentId 智能体ID
     * @param draft true=设计器调试读草稿；false=正式对话/调用读已发布快照
     * @return 可执行的智能体（draft=false 时配置字段来自快照 config_json）
     */
    public AgentDefinition resolveAgent(Long agentId, boolean draft) {
        if (agentId == null) {
            throw new BusinessException("智能体ID不能为空");
        }
        AgentDefinition agent = agentMapper.selectById(agentId);
        if (agent == null) {
            throw new BusinessException("智能体不存在，agentId=" + agentId);
        }
        if (draft) {
            return agent;
        }
        if (agent.getStatus() != null && agent.getStatus() == AgentDefinition.STATUS_DISABLED) {
            throw new BusinessException("智能体[" + agent.getAgentName() + "]已下线，无法使用");
        }
        // published_version：null=从未发布，0=已下线（保留快照），>0=指向线上快照
        if (agent.getPublishedVersion() == null || agent.getPublishedVersion() <= 0) {
            throw new BusinessException("智能体[" + agent.getAgentName() + "]未发布，无法使用");
        }
        AgentDefinitionVersion snap = agentVersionMapper.selectOne(
                new LambdaQueryWrapper<AgentDefinitionVersion>()
                        .eq(AgentDefinitionVersion::getAgentId, agentId)
                        .eq(AgentDefinitionVersion::getVersion, agent.getPublishedVersion()));
        if (snap == null) {
            throw new BusinessException("智能体[" + agent.getAgentName() + "]的版本快照缺失（version="
                    + agent.getPublishedVersion() + "），请重新发布");
        }
        // 返回副本（MyBatis 一级缓存可能复用实体对象，直接改写会污染草稿语义）
        AgentDefinition resolved = copyAgent(agent);
        applyAgentSnapshot(resolved, snap.getConfigJson());
        return resolved;
    }

    /** 智能体定义浅拷贝（快照解析返回独立副本，避免改写缓存实体） */
    private AgentDefinition copyAgent(AgentDefinition src) {
        AgentDefinition copy = new AgentDefinition();
        copy.setAgentId(src.getAgentId());
        copy.setAgentCode(src.getAgentCode());
        copy.setAgentName(src.getAgentName());
        copy.setAvatar(src.getAvatar());
        copy.setCategory(src.getCategory());
        copy.setModelId(src.getModelId());
        copy.setSystemPrompt(src.getSystemPrompt());
        copy.setPrologue(src.getPrologue());
        copy.setTemperature(src.getTemperature());
        copy.setMaxTokens(src.getMaxTokens());
        copy.setToolsJson(src.getToolsJson());
        copy.setKnowledgeIds(src.getKnowledgeIds());
        copy.setVariables(src.getVariables());
        copy.setStatus(src.getStatus());
        copy.setMode(src.getMode());
        copy.setWorkflowId(src.getWorkflowId());
        copy.setPublishedVersion(src.getPublishedVersion());
        copy.setDeptId(src.getDeptId());
        return copy;
    }

    // ============================ 内部方法 ============================

    /** 下线检查：DISABLED 优先给出「已下线」文案（比「未发布」更准确） */
    private void checkNotOffline(WfDefinition def) {
        if (def.getStatus() != null && def.getStatus() == WfDefinition.STATUS_DISABLED) {
            throw new BusinessException("工作流[" + def.getDefName() + "]已下线，无法运行");
        }
    }

    /** 快照 config_json 展开覆盖智能体配置字段（草稿修改不影响线上行为） */
    private void applyAgentSnapshot(AgentDefinition agent, String configJson) {
        Map<String, Object> config = readMap(configJson);
        if (config == null || config.isEmpty()) {
            return;
        }
        if (config.get("modelId") instanceof Number n) {
            agent.setModelId(n.longValue());
        } else if (config.get("modelId") == null) {
            agent.setModelId(null);
        }
        agent.setSystemPrompt(str(config.get("systemPrompt")));
        agent.setPrologue(str(config.get("prologue")));
        agent.setTemperature(config.get("temperature") instanceof Number n ? n.doubleValue() : null);
        agent.setMaxTokens(config.get("maxTokens") instanceof Number n ? n.intValue() : null);
        agent.setToolsJson(toolsJson(config.get("tools")));
        agent.setKnowledgeIds(str(config.get("knowledgeIds")));
        agent.setVariables(str(config.get("variables")));
        agent.setMode(str(config.get("mode")));
        if (config.get("workflowId") instanceof Number n) {
            agent.setWorkflowId(n.longValue());
        } else if (config.get("workflowId") == null) {
            agent.setWorkflowId(null);
        }
        List<Long> skillIds = new ArrayList<>();
        if (config.get("skillIds") instanceof List<?> list) {
            for (Object item : list) {
                if (item instanceof Number n) {
                    skillIds.add(n.longValue());
                }
            }
        }
        agent.setSkillIds(skillIds);
    }

    private Map<String, Object> readMap(String json) {
        if (StrUtil.isBlank(json)) {
            return null;
        }
        try {
            return objectMapper.readValue(json, new TypeReference<Map<String, Object>>() {
            });
        } catch (Exception e) {
            log.warn("快照 config_json 解析失败：{}", e.getMessage());
            return null;
        }
    }

    private String str(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    /** tools 字段序列化回 JSON 字符串（保持 toolsJson 存储形态） */
    private String toolsJson(Object tools) {
        if (tools == null) {
            return null;
        }
        if (tools instanceof String text) {
            return text;
        }
        try {
            return objectMapper.writeValueAsString(tools);
        } catch (Exception e) {
            return null;
        }
    }

    /** 快照技能ID列表解析：空/非法按空列表处理 */
    public List<Long> parseSkillIds(String skillIdsJson) {
        List<Long> ids = new ArrayList<>();
        if (StrUtil.isBlank(skillIdsJson)) {
            return ids;
        }
        try {
            List<Object> raw = objectMapper.readValue(skillIdsJson, new TypeReference<List<Object>>() {
            });
            if (raw != null) {
                for (Object item : raw) {
                    if (item instanceof Number n) {
                        ids.add(n.longValue());
                    }
                }
            }
        } catch (Exception e) {
            log.warn("快照技能ID解析失败：{}", e.getMessage());
        }
        return ids;
    }

    /** 技能ID列表序列化为快照 JSON（供 publish 写入 skill_ids_json） */
    public String writeSkillIds(List<Long> skillIds) {
        List<Long> safe = skillIds == null ? List.of() : skillIds;
        try {
            return objectMapper.writeValueAsString(safe);
        } catch (Exception e) {
            return "[]";
        }
    }
}
