package com.aip.platform.tools.core;

import cn.hutool.core.util.StrUtil;
import com.aip.platform.common.BusinessException;
import com.aip.platform.skill.entity.SkillScript;
import com.aip.platform.skill.script.ScriptResult;
import com.aip.platform.skill.service.ISkillScriptService;
import com.aip.platform.tools.entity.ToolDefinition;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * 技能脚本工具 provider（6.4，registry spec: Skill script tools）
 *
 * <p>{@code refId}=脚本 scriptId。入参 Schema 由 {@code paramDesc}（JSON 样例）推导：
 * 类型从样例值推断（integer/string/number/boolean/array/object），全部设为可选，
 * 属性 description 携带样例说明。执行调 {@link ISkillScriptService#run}。</p>
 *
 * <p>脚本被删除 → selectDetail 返回 null → 工具失效（不可调用）。</p>
 */
@Slf4j
@Component
public class SkillScriptToolProvider implements ToolProvider {

    private final ISkillScriptService scriptService;
    private final ObjectMapper objectMapper;

    public SkillScriptToolProvider(ISkillScriptService scriptService, ObjectMapper objectMapper) {
        this.scriptService = scriptService;
        this.objectMapper = objectMapper;
    }

    @Override
    public String toolType() {
        return ToolDefinition.TYPE_SKILL_SCRIPT;
    }

    @Override
    public ToolHandle resolve(ToolDefinition tool) {
        Long scriptId = tool.getRefId();
        if (scriptId == null) {
            throw new BusinessException("脚本工具[" + tool.getToolName() + "]缺少来源脚本（refId）");
        }
        SkillScript script = scriptService.selectDetail(scriptId);
        if (script == null) {
            throw new BusinessException("脚本工具[" + tool.getToolName() + "]来源脚本已被删除，工具已失效");
        }
        String schema = inferSchema(script.getParamDesc());
        return new SkillScriptHandle(tool, script, schema, scriptService, objectMapper);
    }

    /** paramDesc JSON 样例推导 Schema：类型从样例值推断，全部可选，description 含样例 */
    String inferSchema(String paramDesc) {
        ObjectNode schema = objectMapper.createObjectNode();
        schema.put("type", "object");
        ObjectNode properties = schema.putObject("properties");
        try {
            JsonNode sample = objectMapper.readTree(StrUtil.blankToDefault(paramDesc, "{}"));
            if (sample.isObject()) {
                sample.properties().forEach(entry -> {
                    ObjectNode prop = properties.putObject(entry.getKey());
                    prop.put("type", inferType(entry.getValue()));
                    String sampleText = entry.getValue().toString();
                    if (sampleText.length() <= 100) {
                        prop.put("description", "样例值：" + sampleText);
                    }
                });
            }
        } catch (Exception e) {
            log.debug("paramDesc 不是合法 JSON 样例，Schema 降级为空对象：{}", e.getMessage());
        }
        return schema.toString();
    }

    private String inferType(JsonNode sample) {
        if (sample.isInt() || sample.isLong()) {
            return "integer";
        }
        if (sample.isNumber()) {
            return "number";
        }
        if (sample.isBoolean()) {
            return "boolean";
        }
        if (sample.isArray()) {
            return "array";
        }
        if (sample.isObject()) {
            return "object";
        }
        return "string";
    }

    /** 脚本工具执行 */
    static class SkillScriptHandle implements ToolHandle {

        private final ToolDefinition tool;
        private final SkillScript script;
        private final String schema;
        private final ISkillScriptService scriptService;
        private final ObjectMapper objectMapper;

        SkillScriptHandle(ToolDefinition tool, SkillScript script, String schema,
                           ISkillScriptService scriptService, ObjectMapper objectMapper) {
            this.tool = tool;
            this.script = script;
            this.schema = schema;
            this.scriptService = scriptService;
            this.objectMapper = objectMapper;
        }

        @Override
        public String name() {
            // 名称清洗（6.7）：脚本编码 cost.report → cost_report，originalRef 映射回原脚本
            return ToolNameSanitizer.sanitize(script.getScriptCode());
        }

        @Override
        public String description() {
            return StrUtil.isBlank(script.getDescription())
                    ? StrUtil.blankToDefault(tool.getDescription(), "执行技能脚本 " + script.getScriptName())
                    : script.getDescription();
        }

        @Override
        public String jsonSchema() {
            return schema;
        }

        @Override
        public String originalRef() {
            return "script:" + script.getScriptId();
        }

        @Override
        public String execute(String argsJson) {
            // 每次执行重查脚本（删除即时失效）
            SkillScript current = scriptService.selectDetail(script.getScriptId());
            if (current == null) {
                throw new BusinessException("脚本[" + script.getScriptCode() + "]已被删除，工具不可用");
            }
            String safeArgs = StrUtil.blankToDefault(argsJson, "{}");
            ScriptResult result = scriptService.run(script.getScriptId(), safeArgs,
                    ISkillScriptService.BIZ_AGENT, String.valueOf(tool.getToolId()));
            if (result == null || !result.isSuccess()) {
                String reason = result == null ? "无执行结果"
                        : (result.isTimedOut() ? "脚本执行超时" : StrUtil.nullToDefault(result.getStderr(),
                        StrUtil.nullToDefault(result.getErrorMsg(), "未知错误")));
                throw new BusinessException("脚本工具[" + script.getScriptCode() + "]执行失败：" + reason);
            }
            // stdout 合法 JSON 原样返回，否则包装为 {output: 文本}
            String stdout = StrUtil.nullToEmpty(result.getStdout()).trim();
            if (!stdout.isEmpty()) {
                try {
                    JsonNode parsed = objectMapper.readTree(stdout);
                    return objectMapper.writeValueAsString(Map.of(
                            "exitCode", result.getExitCode() == null ? 0 : result.getExitCode(),
                            "output", parsed));
                } catch (Exception ignored) {
                    // 走文本包装
                }
            }
            return objectMapper.valueToTree(Map.of(
                    "exitCode", result.getExitCode() == null ? 0 : result.getExitCode(),
                    "output", stdout)).toString();
        }
    }
}
