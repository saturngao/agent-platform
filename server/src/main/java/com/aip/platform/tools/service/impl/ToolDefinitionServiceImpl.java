package com.aip.platform.tools.service.impl;

import cn.hutool.core.util.StrUtil;
import com.aip.platform.common.BusinessException;
import com.aip.platform.common.PageQuery;
import com.aip.platform.common.PageResult;
import com.aip.platform.common.SecurityUtils;
import com.aip.platform.tools.core.ToolHandle;
import com.aip.platform.tools.core.ToolRegistry;
import com.aip.platform.tools.dto.ToolQuery;
import com.aip.platform.tools.entity.ToolDefinition;
import com.aip.platform.tools.mapper.ToolDefinitionMapper;
import com.aip.platform.tools.service.IToolDefinitionService;
import com.aip.platform.workflow.entity.WfDefinition;
import com.aip.platform.workflow.snapshot.SnapshotResolver;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.parameters.Parameter;
import io.swagger.v3.parser.OpenAPIV3Parser;
import io.swagger.v3.parser.core.models.SwaggerParseResult;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 工具注册中心服务实现（6.1/6.6/6.8）
 *
 * <p>编码全局唯一；部门数据范围（超管全部，普通用户本部门 + 全局内置 deptId=null）；
 * WORKFLOW 类型注册/修改时校验来源工作流已发布。</p>
 */
@Slf4j
@Service
public class ToolDefinitionServiceImpl extends ServiceImpl<ToolDefinitionMapper, ToolDefinition>
        implements IToolDefinitionService {

    private final ToolRegistry toolRegistry;
    private final SnapshotResolver snapshotResolver;
    private final com.fasterxml.jackson.databind.ObjectMapper objectMapper;

    public ToolDefinitionServiceImpl(ToolRegistry toolRegistry,
                                     SnapshotResolver snapshotResolver,
                                     com.fasterxml.jackson.databind.ObjectMapper objectMapper) {
        this.toolRegistry = toolRegistry;
        this.snapshotResolver = snapshotResolver;
        this.objectMapper = objectMapper;
    }

    // ============================ 查询 ============================

    @Override
    public PageResult<ToolDefinition> selectPage(PageQuery page, ToolQuery query) {
        LambdaQueryWrapper<ToolDefinition> wrapper = new LambdaQueryWrapper<>();
        if (query != null) {
            if (StrUtil.isNotBlank(query.getKeyword())) {
                wrapper.and(w -> w.like(ToolDefinition::getToolName, query.getKeyword())
                        .or().like(ToolDefinition::getToolCode, query.getKeyword()));
            }
            if (StrUtil.isNotBlank(query.getToolType())) {
                wrapper.eq(ToolDefinition::getToolType, query.getToolType());
            }
            if (query.getStatus() != null) {
                wrapper.eq(ToolDefinition::getStatus, query.getStatus());
            }
        }
        applyDeptScope(wrapper);
        wrapper.orderByDesc(ToolDefinition::getToolId);
        Page<ToolDefinition> pageObj = new Page<>(page.getPageNum(), page.getPageSize());
        Page<ToolDefinition> result = this.page(pageObj, wrapper);
        return PageResult.of(result.getRecords(), result.getTotal(), result.getCurrent(), result.getSize());
    }

    @Override
    public ToolDefinition selectDetail(Long toolId) {
        return getById(toolId);
    }

    @Override
    public List<ToolDefinition> selectOptions() {
        LambdaQueryWrapper<ToolDefinition> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(ToolDefinition::getStatus, ToolDefinition.STATUS_ENABLED);
        applyDeptScope(wrapper);
        wrapper.orderByAsc(ToolDefinition::getToolName);
        return list(wrapper);
    }

    @Override
    public ToolDefinition selectByCode(String toolCode) {
        if (StrUtil.isBlank(toolCode)) {
            return null;
        }
        return getOne(new LambdaQueryWrapper<ToolDefinition>()
                .eq(ToolDefinition::getToolCode, toolCode));
    }

    // ============================ 保存 ============================

    @Override
    public int insertTool(ToolDefinition tool) {
        normalize(tool);
        checkCodeUnique(tool);
        checkSource(tool);
        return baseMapper.insert(tool);
    }

    @Override
    public int updateTool(ToolDefinition tool) {
        if (tool == null || tool.getToolId() == null) {
            throw new BusinessException("工具ID不能为空");
        }
        ToolDefinition exists = getById(tool.getToolId());
        if (exists == null) {
            throw new BusinessException("工具不存在，toolId=" + tool.getToolId());
        }
        normalize(tool);
        checkCodeUnique(tool);
        checkSource(tool);
        // 空字段不覆盖（configJson/inputSchema 清空语义走显式传空串）
        return baseMapper.updateById(tool);
    }

    @Override
    public int deleteTools(List<Long> toolIds) {
        if (toolIds == null || toolIds.isEmpty()) {
            throw new BusinessException("请选择要删除的工具");
        }
        return baseMapper.deleteByIds(toolIds);
    }

    @Override
    public int changeStatus(Long toolId, Integer status) {
        if (toolId == null || status == null
                || (status != ToolDefinition.STATUS_ENABLED && status != ToolDefinition.STATUS_DISABLED)) {
            throw new BusinessException("参数不合法");
        }
        ToolDefinition patch = new ToolDefinition();
        patch.setToolId(toolId);
        patch.setStatus(status);
        return baseMapper.updateById(patch);
    }

    // ============================ 试运行（6.8） ============================

    @Override
    public Map<String, Object> testRun(Long toolId, String argsJson) {
        ToolHandle handle = resolveHandle(toolId);
        Map<String, Object> result = new LinkedHashMap<>(8);
        long start = System.currentTimeMillis();
        try {
            String output = handle.execute(StrUtil.blankToDefault(argsJson, "{}"));
            result.put("success", true);
            result.put("result", prettyJson(output));
        } catch (Exception e) {
            result.put("success", false);
            result.put("errorMsg", StrUtil.nullToDefault(e.getMessage(), "执行失败"));
        }
        result.put("costMs", System.currentTimeMillis() - start);
        result.put("toolName", handle.name());
        return result;
    }

    @Override
    public ToolHandle resolveHandle(Long toolId) {
        return toolRegistry.resolve(toolId);
    }

    // ============================ OpenAPI 导入（6.6） ============================

    @Override
    public Map<String, Object> importOpenApi(String content) {
        if (StrUtil.isBlank(content)) {
            throw new BusinessException("OpenAPI 文档内容不能为空");
        }
        SwaggerParseResult parsed;
        try {
            parsed = new OpenAPIV3Parser().readContents(content, null, null);
        } catch (Exception e) {
            throw new BusinessException("OpenAPI 文档解析失败：" + e.getMessage());
        }
        if (parsed.getMessages() != null && !parsed.getMessages().isEmpty()) {
            throw new BusinessException("OpenAPI 文档解析失败：" + String.join("; ", parsed.getMessages()));
        }
        OpenAPI openApi = parsed.getOpenAPI();
        if (openApi == null || openApi.getPaths() == null || openApi.getPaths().isEmpty()) {
            throw new BusinessException("OpenAPI 文档不含任何路径（paths），无法导入");
        }

        List<String> imported = new ArrayList<>();
        List<String> skipped = new ArrayList<>();
        openApi.getPaths().forEach((path, pathItem) -> {
            if (pathItem == null) {
                return;
            }
            // GET/POST/PUT/DELETE/PATCH 各成一个工具（Map.of 不允许 null 值，缺失 method 为 null 走下方守卫跳过）
            Map<String, Operation> operations = new LinkedHashMap<>();
            operations.put("GET", pathItem.getGet());
            operations.put("POST", pathItem.getPost());
            operations.put("PUT", pathItem.getPut());
            operations.put("DELETE", pathItem.getDelete());
            operations.put("PATCH", pathItem.getPatch());
            operations.forEach((method, operation) -> {
                if (operation == null) {
                    return;
                }
                String toolCode = StrUtil.blankToDefault(operation.getOperationId(),
                        sanitize(path) + "_" + method.toLowerCase());
                if (selectByCode(toolCode) != null) {
                    skipped.add(toolCode);
                    return;
                }
                baseMapper.insert(buildHttpTool(toolCode, method, path, operation));
                imported.add(toolCode);
            });
        });
        Map<String, Object> result = new LinkedHashMap<>(4);
        result.put("imported", imported);
        result.put("skipped", skipped);
        result.put("count", imported.size());
        return result;
    }

    /** operation → CUSTOM_HTTP 工具（参数映射 + config_json） */
    private ToolDefinition buildHttpTool(String toolCode, String method, String path, Operation operation) {
        ToolDefinition tool = new ToolDefinition();
        tool.setToolCode(toolCode);
        tool.setToolName(StrUtil.blankToDefault(operation.getSummary(), operation.getDescription()) != null
                ? StrUtil.blankToDefault(operation.getSummary(), String.valueOf(operation.getDescription()))
                : toolCode);
        tool.setToolType(ToolDefinition.TYPE_CUSTOM_HTTP);
        tool.setDescription(operation.getDescription() == null
                ? StrUtil.blankToDefault(operation.getSummary(), toolCode)
                : operation.getDescription());
        tool.setStatus(ToolDefinition.STATUS_ENABLED);
        tool.setDeptId(SecurityUtils.getDeptId());

        Map<String, Object> config = new LinkedHashMap<>();
        config.put("method", method);
        // 服务器地址：OpenAPI servers[0].url + path（无 servers 时只存 path，调用前需人工补 URL）
        String baseUrl = "";
        if (operation.getServers() != null && !operation.getServers().isEmpty()
                && operation.getServers().get(0).getUrl() != null) {
            baseUrl = operation.getServers().get(0).getUrl();
        }
        config.put("url", StrUtil.blankToDefault(baseUrl, "") + path);
        List<Map<String, Object>> params = new ArrayList<>();
        if (operation.getParameters() != null) {
            for (Parameter parameter : operation.getParameters()) {
                Map<String, Object> param = new LinkedHashMap<>();
                param.put("name", parameter.getName());
                param.put("in", StrUtil.blankToDefault(parameter.getIn(), "query"));
                param.put("required", Boolean.TRUE.equals(parameter.getRequired()));
                param.put("type", schemaType(parameter.getSchema()));
                if (parameter.getDescription() != null) {
                    param.put("description", parameter.getDescription());
                }
                params.add(param);
            }
        }
        config.put("params", params);
        tool.setConfigJson(writeJson(config));
        tool.setInputSchema(writeJson(schemaOf(params)));
        return tool;
    }

    private String schemaType(io.swagger.v3.oas.models.media.Schema<?> schema) {
        if (schema == null || schema.getType() == null) {
            return "string";
        }
        return switch (schema.getType()) {
            case "integer" -> "integer";
            case "number" -> "number";
            case "boolean" -> "boolean";
            case "array" -> "array";
            case "object" -> "object";
            default -> "string";
        };
    }

    private Map<String, Object> schemaOf(List<Map<String, Object>> params) {
        Map<String, Object> schema = new LinkedHashMap<>();
        Map<String, Object> properties = new LinkedHashMap<>();
        List<String> required = new ArrayList<>();
        for (Map<String, Object> param : params) {
            String name = String.valueOf(param.get("name"));
            Map<String, Object> prop = new LinkedHashMap<>();
            prop.put("type", param.getOrDefault("type", "string"));
            if (param.get("description") != null) {
                prop.put("description", param.get("description"));
            }
            properties.put(name, prop);
            if (Boolean.TRUE.equals(param.get("required"))) {
                required.add(name);
            }
        }
        schema.put("type", "object");
        schema.put("properties", properties);
        if (!required.isEmpty()) {
            schema.put("required", required);
        }
        return schema;
    }

    private String sanitize(String text) {
        return text == null ? "api" : text.replaceAll("[^A-Za-z0-9_-]", "_");
    }

    private String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            log.warn("序列化失败：{}", e.getMessage());
            return "{}";
        }
    }

    private String prettyJson(String raw) {
        if (StrUtil.isBlank(raw)) {
            return raw;
        }
        try {
            Object parsed = objectMapper.readValue(raw, Object.class);
            return objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(parsed);
        } catch (Exception ignored) {
            return raw;
        }
    }

    // ============================ 校验 ============================

    private void normalize(ToolDefinition tool) {
        if (tool == null) {
            return;
        }
        if (StrUtil.isBlank(tool.getToolCode())) {
            throw new BusinessException("工具编码不能为空");
        }
        tool.setToolCode(tool.getToolCode().trim());
        if (StrUtil.isBlank(tool.getToolName())) {
            throw new BusinessException("工具名称不能为空");
        }
        if (StrUtil.isBlank(tool.getToolType())) {
            throw new BusinessException("工具类型不能为空");
        }
        if (tool.getStatus() == null) {
            tool.setStatus(ToolDefinition.STATUS_ENABLED);
        }
        if (tool.getDeptId() == null && !ToolDefinition.TYPE_BUILTIN.equals(tool.getToolType())) {
            tool.setDeptId(SecurityUtils.getDeptId());
        }
    }

    /** 编码全局唯一 */
    private void checkCodeUnique(ToolDefinition tool) {
        Long count = baseMapper.selectCount(new LambdaQueryWrapper<ToolDefinition>()
                .eq(ToolDefinition::getToolCode, tool.getToolCode())
                .ne(tool.getToolId() != null, ToolDefinition::getToolId, tool.getToolId()));
        if (count != null && count > 0) {
            throw new BusinessException("工具编码[" + tool.getToolCode() + "]已存在");
        }
    }

    /** 来源校验：WORKFLOW 必须已发布（registry spec: Register unpublished workflow → 拒绝） */
    private void checkSource(ToolDefinition tool) {
        if (ToolDefinition.TYPE_WORKFLOW.equals(tool.getToolType())) {
            if (tool.getRefId() == null) {
                throw new BusinessException("工作流工具必须选择来源工作流（refId）");
            }
            // 只能注册已发布的工作流（resolveWorkflow 抛"未发布"）
            snapshotResolver.resolveWorkflow(tool.getRefId(), false);
        }
        if (ToolDefinition.TYPE_SKILL_SCRIPT.equals(tool.getToolType()) && tool.getRefId() == null) {
            throw new BusinessException("脚本工具必须选择来源脚本（refId）");
        }
    }

    /** 部门数据范围：超管全部；普通用户本部门 + 全局内置（deptId null） */
    private void applyDeptScope(LambdaQueryWrapper<ToolDefinition> wrapper) {
        if (SecurityUtils.isSuperAdmin()) {
            return;
        }
        Long deptId = SecurityUtils.getDeptId();
        wrapper.and(w -> w.eq(ToolDefinition::getDeptId, deptId)
                .or().isNull(ToolDefinition::getDeptId));
    }
}
