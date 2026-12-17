package com.aip.platform.tools.core;

import cn.hutool.core.util.StrUtil;
import com.aip.platform.common.BusinessException;
import com.aip.platform.tools.entity.ToolDefinition;
import com.aip.platform.tools.mapper.ToolDefinitionMapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 工具注册中心（design D7 / 6.1）
 *
 * <p>按 {@code toolId} 解析 {@link ToolHandle}：查 tool_definition → 校验状态 →
 * 按 toolType 路由到对应 {@link ToolProvider}。provider 实现由任务组 6 填充，
 * 未注册 provider 的类型给出明确错误（6.x 接线前 tool 节点对 BUILTIN 等类型暂不可用，
 * WORKFLOW/SKILL_SCRIPT 等 provider 就绪后自动可用）。</p>
 */
@Slf4j
@Component
public class ToolRegistry {

    private final ToolDefinitionMapper toolMapper;
    private final ObjectMapper objectMapper;
    private final Map<String, ToolProvider> providers = new HashMap<>();

    public ToolRegistry(ToolDefinitionMapper toolMapper, List<ToolProvider> providerList,
                        ObjectMapper objectMapper) {
        this.toolMapper = toolMapper;
        this.objectMapper = objectMapper;
        if (providerList != null) {
            providerList.forEach(p -> providers.put(p.toolType(), p));
        }
        log.info("工具注册中心就绪，已加载 provider：{}", providers.keySet());
    }

    /**
     * 按工具ID解析可执行工具
     *
     * @param toolId 工具ID
     * @return 可执行工具
     * @throws BusinessException 工具不存在/已停用/类型不支持/跨部门无权使用
     */
    public ToolHandle resolve(Long toolId) {
        if (toolId == null) {
            throw new BusinessException("工具ID不能为空");
        }
        ToolDefinition tool = toolMapper.selectById(toolId);
        if (tool == null) {
            throw new BusinessException("工具不存在，toolId=" + toolId);
        }
        if (tool.getStatus() != null && tool.getStatus() == ToolDefinition.STATUS_DISABLED) {
            throw new BusinessException("工具[" + tool.getToolName() + "]已停用");
        }
        checkDeptUsable(tool);
        ToolProvider provider = providers.get(tool.getToolType());
        if (provider == null) {
            throw new BusinessException("工具类型[" + StrUtil.nullToEmpty(tool.getToolType())
                    + "]暂未支持（provider 未注册），工具=" + tool.getToolName());
        }
        return provider.resolve(tool);
    }

    /**
     * 解析智能体的工具绑定（7.1，orchestration spec: Agent tools）
     *
     * <p>{@code tools_json} 兼容三种形态：{@code [toolId]}（前端勾选）、
     * {@code [{"type":"WORKFLOW","refId":1}]}（快照引用）、旧版 {@code ["toolCode"]}
     * （技能脚本编码）。逐项解析：停用/不存在/跨部门/来源失效的项跳过并记日志，
     * 其余正常可用（spec: Tool unavailable at runtime）。</p>
     *
     * @param toolsJson 智能体 tools_json 快照
     * @param agentId 记录日志用
     * @return 可执行工具列表（可能为空）
     */
    public List<ToolHandle> resolveForAgent(String toolsJson, Long agentId) {
        List<ToolHandle> handles = new ArrayList<>();
        if (StrUtil.isBlank(toolsJson)) {
            return handles;
        }
        JsonNode array;
        try {
            array = objectMapper.readTree(toolsJson);
        } catch (Exception e) {
            log.warn("智能体工具绑定解析失败 agentId={}：{}", agentId, e.getMessage());
            return handles;
        }
        if (array == null || !array.isArray()) {
            return handles;
        }
        for (JsonNode item : array) {
            if (item == null || item.isNull()) {
                continue;
            }
            try {
                ToolHandle handle = resolveAgentToolItem(item, agentId);
                if (handle != null) {
                    handles.add(handle);
                }
            } catch (Exception e) {
                // 单个工具失效不阻断整个智能体（spec: Tool unavailable at runtime）
                log.warn("智能体工具不可用 agentId={} item={}：{}", agentId, item, e.getMessage());
            }
        }
        return handles;
    }

    /** 解析单个绑定项：数字=toolId；对象={type,refId} 或旧版 {toolCode}；字符串=toolCode */
    private ToolHandle resolveAgentToolItem(JsonNode item, Long agentId) {
        if (item.isNumber()) {
            return resolve(item.asLong());
        }
        if (item.isObject()) {
            // {type, refId}：按类型与来源反查 tool_definition
            String type = item.path("type").asText("");
            JsonNode refId = item.get("refId");
            if (!type.isEmpty() && refId != null && refId.isNumber()) {
                ToolDefinition tool = toolMapper.selectOne(
                        new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<ToolDefinition>()
                                .eq(ToolDefinition::getToolType, type)
                                .eq(ToolDefinition::getRefId, refId.asLong())
                                .last("LIMIT 1"));
                return tool == null ? null : resolve(tool.getToolId());
            }
            // 旧版 {toolCode: "脚本编码"}
            String code = item.path("toolCode").asText("");
            if (!code.isEmpty()) {
                return resolveByCode(code);
            }
            return null;
        }
        if (item.isTextual()) {
            String text = item.asText().trim();
            if (text.isEmpty()) {
                return null;
            }
            // 旧版数组 ["脚本编码"]；若恰为数字串也按 toolId 试一次
            if (text.chars().allMatch(Character::isDigit)) {
                try {
                    return resolve(Long.parseLong(text));
                } catch (Exception e) {
                    // 数字串不是有效 toolId 时按编码处理
                }
            }
            return resolveByCode(text);
        }
        return null;
    }

    /** 按编码解析（旧版 tools_json 直接存脚本编码） */
    private ToolHandle resolveByCode(String toolCode) {
        ToolDefinition tool = toolMapper.selectOne(
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<ToolDefinition>()
                        .eq(ToolDefinition::getToolCode, toolCode)
                        .last("LIMIT 1"));
        return tool == null ? null : resolve(tool.getToolId());
    }

    /**
     * 部门数据范围（registry spec: Tool execution isolation by department）：
     * 工具归属部门；用户只能使用本部门工具，超级管理员除外；deptId 为空的内置工具全局可用。
     */
    private void checkDeptUsable(ToolDefinition tool) {
        if (tool.getDeptId() == null) {
            return; // 内置/全局工具
        }
        if (com.aip.platform.common.SecurityUtils.isSuperAdmin()) {
            return;
        }
        Long userDeptId = com.aip.platform.common.SecurityUtils.getDeptId();
        if (!tool.getDeptId().equals(userDeptId)) {
            throw new BusinessException("无权使用工具[" + tool.getToolName() + "]（归属其它部门）");
        }
    }
}
