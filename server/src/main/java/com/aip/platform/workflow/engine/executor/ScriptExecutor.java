package com.aip.platform.workflow.engine.executor;

import cn.hutool.core.util.StrUtil;
import com.aip.platform.common.BusinessException;
import com.aip.platform.skill.script.ScriptResult;
import com.aip.platform.skill.service.ISkillScriptService;
import com.aip.platform.workflow.dto.GraphNode;
import com.aip.platform.workflow.engine.NodeData;
import com.aip.platform.workflow.engine.NodeExecutor;
import com.aip.platform.workflow.engine.NodeType;
import com.aip.platform.workflow.engine.WorkflowContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 脚本节点执行器（4.7，node-library spec: Script node / design D9）
 *
 * <p>data 约定：{@code code}（Python 代码）、{@code params}（入参 Map，值支持变量渲染）、
 * {@code timeoutSec}（默认 30）。</p>
 *
 * <p>执行走沙箱化 {@link ISkillScriptService#runInline}；stdout 为合法 JSON 时输出解析对象，
 * 否则原样文本；非零退出/超时 → 节点失败（错误含截断 stderr / 超时提示）。</p>
 */
@Slf4j
@Component
public class ScriptExecutor implements NodeExecutor {

    /** 默认脚本超时（秒） */
    private static final int DEFAULT_TIMEOUT_SEC = 30;

    private final ISkillScriptService scriptService;
    private final com.fasterxml.jackson.databind.ObjectMapper objectMapper;

    public ScriptExecutor(ISkillScriptService scriptService,
                          com.fasterxml.jackson.databind.ObjectMapper objectMapper) {
        this.scriptService = scriptService;
        this.objectMapper = objectMapper;
    }

    @Override
    public String getType() {
        return NodeType.SCRIPT.getCode();
    }

    @Override
    public void execute(GraphNode node, WorkflowContext context) {
        Map<String, Object> data = NodeData.of(node);
        String code = NodeData.str(data.get("code"));
        if (code.isEmpty()) {
            throw new BusinessException("脚本节点[" + node.getName() + "]未配置 code（Python 代码）");
        }

        // 入参渲染：Map 值逐项渲染（纯占位符 {{x}} 保留原始类型）
        Map<String, Object> params = new LinkedHashMap<>();
        Object rawParams = data.get("params");
        if (rawParams instanceof Map<?, ?> map) {
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                String key = String.valueOf(entry.getKey());
                Object value = entry.getValue();
                if (value instanceof String text) {
                    params.put(key, resolvePlain(context, text));
                } else {
                    params.put(key, value);
                }
            }
        }

        Integer timeoutSec = NodeData.toInteger(data.get("timeoutSec"));
        if (timeoutSec == null || timeoutSec <= 0) {
            timeoutSec = DEFAULT_TIMEOUT_SEC;
        }

        String paramsJson;
        try {
            paramsJson = objectMapper.writeValueAsString(params);
        } catch (Exception e) {
            throw new BusinessException("脚本节点[" + node.getName() + "]入参序列化失败：" + e.getMessage());
        }

        ScriptResult result = scriptService.runInline(code, paramsJson, timeoutSec, null);
        if (result == null || !result.isSuccess()) {
            String reason;
            if (result == null) {
                reason = "无执行结果";
            } else if (result.isTimedOut()) {
                reason = "脚本执行超过 " + timeoutSec + "s 超时，进程树已终止";
            } else {
                reason = "退出码 " + result.getExitCode() + "，stderr："
                        + StrUtil.nullToEmpty(truncate(result.getStderr()));
            }
            throw new BusinessException("脚本节点[" + node.getName() + "]执行失败：" + reason);
        }

        context.setNodeOutput(node, parseStdout(result.getStdout()));
        log.debug("脚本节点[{}]执行完成，exitCode={} 耗时={}ms", node.getName(),
                result.getExitCode(), result.getCostMs());
    }

    /** stdout 解析：合法 JSON 转 Map/List，否则原样字符串 */
    private Object parseStdout(String stdout) {
        if (StrUtil.isBlank(stdout)) {
            return "";
        }
        try {
            return objectMapper.readValue(stdout, Object.class);
        } catch (Exception ignored) {
            return stdout.trim();
        }
    }

    /** 错误信息截断（error_msg 上限保护） */
    private String truncate(String text) {
        if (text == null) {
            return "";
        }
        return text.length() <= 500 ? text : text.substring(0, 500) + "...";
    }

    /** 纯占位符（{{x}}）取原始值，否则按模板渲染字符串 */
    private Object resolvePlain(WorkflowContext context, String text) {
        String trimmed = text.trim();
        if (trimmed.startsWith("{{") && trimmed.endsWith("}}") && trimmed.indexOf("}}", 2) == trimmed.length() - 2) {
            return context.getVariable(trimmed.substring(2, trimmed.length() - 2).trim());
        }
        return context.render(text);
    }
}
