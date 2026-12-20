package com.aip.platform.workflow.engine.executor;

import cn.hutool.core.util.StrUtil;
import com.aip.platform.common.BusinessException;
import com.aip.platform.common.Constants;
import com.aip.platform.llm.client.LlmClient;
import com.aip.platform.llm.client.LlmMessage;
import com.aip.platform.llm.client.LlmResponse;
import com.aip.platform.llm.entity.LlmModel;
import com.aip.platform.workflow.dto.GraphNode;
import com.aip.platform.workflow.engine.NodeData;
import com.aip.platform.workflow.engine.NodeExecutor;
import com.aip.platform.workflow.engine.NodeType;
import com.aip.platform.workflow.engine.WorkflowContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 大模型节点执行器（4.9 增强，node-library spec: LLM node）
 *
 * <p>data 约定：modelId（为空时使用默认模型）、systemPrompt、userPrompt（必填）、
 * temperature、maxTokens、outputVar；增强字段：</p>
 * <ul>
 *   <li>{@code outputSchema}（JSON Schema 字符串）：结构化输出——模型 supportJson 时提示词注入
 *       JSON 约束（LlmClient 据此自动开启 response_format），否则仅提示词约束；
 *       返回内容解析为 JSON 并按 Schema 校验（必填/类型不符 → 节点失败）</li>
 *   <li>{@code images}（图片 URL 列表，支持变量渲染）：多模态输入——模型 supportVision=0 时
 *       执行前校验失败</li>
 * </ul>
 *
 * <p>节点级超时由 GraphScheduler 的 data.timeoutMs/看门狗机制承担（2.5 已实现），此处不重复。</p>
 */
@Slf4j
@Component
public class LlmExecutor implements NodeExecutor {

    private final LlmClient llmClient;

    /** 技能服务：把工作流挂载的技能注入系统提示词 */
    private final com.aip.platform.skill.service.ISkillService skillService;

    private final com.fasterxml.jackson.databind.ObjectMapper objectMapper;

    public LlmExecutor(LlmClient llmClient,
                       com.aip.platform.skill.service.ISkillService skillService,
                       com.fasterxml.jackson.databind.ObjectMapper objectMapper) {
        this.llmClient = llmClient;
        this.skillService = skillService;
        this.objectMapper = objectMapper;
    }

    @Override
    public String getType() {
        return NodeType.LLM.getCode();
    }

    @Override
    public void execute(GraphNode node, WorkflowContext context) {
        Map<String, Object> data = NodeData.of(node);

        String userPrompt = context.render(NodeData.str(data.get("userPrompt")));
        if (StrUtil.isBlank(userPrompt)) {
            throw new BusinessException("大模型节点[" + node.getName() + "]未配置 userPrompt（用户提示词）");
        }
        String systemPrompt = context.render(NodeData.str(data.get("systemPrompt")));
        String outputSchema = NodeData.str(data.get("outputSchema"));
        List<String> images = renderImages(context, data.get("images"));

        Long modelId = NodeData.toLong(data.get("modelId"));
        LlmModel model = llmClient.getOrLoadModel(modelId);

        // 图片输入校验（spec: Image inputs on non-vision model → 执行前失败）
        if (!images.isEmpty() && (model.getSupportVision() == null || model.getSupportVision() != 1)) {
            throw new BusinessException("大模型节点[" + node.getName() + "]模型[" + model.getModelName()
                    + "]不支持图片输入，请更换多模态模型或移除图片配置");
        }

        // 结构化输出：提示词注入 JSON 约束（supportJson 时 LlmClient 自动开 response_format）
        String effectiveSystemPrompt = systemPrompt;
        if (StrUtil.isNotBlank(outputSchema)) {
            String jsonConstraint = "\n\n[输出要求] 你的回复必须是一个符合以下 JSON Schema 的 JSON 对象，"
                    + "不要输出任何 JSON 以外的内容（包括解释、markdown 代码块标记）：\n"
                    + outputSchema + "\n请在提示词中明确这是 json 输出任务。";
            effectiveSystemPrompt = (StrUtil.isBlank(systemPrompt) ? "" : systemPrompt) + jsonConstraint;
        }

        // 把该工作流挂载的技能正文追加进系统提示词
        // versioning spec：快照运行时按快照冻结的技能列表注入，草稿改绑定不影响线上
        try {
            Long defId = context.getInstance() == null ? null : context.getInstance().getDefId();
            String skillPrompt;
            if (context.getSnapshotSkillIds() != null) {
                skillPrompt = skillService.buildSkillPromptByIds(context.getSnapshotSkillIds());
            } else if (defId != null) {
                skillPrompt = skillService.buildSkillPrompt(
                        com.aip.platform.skill.entity.SkillBinding.BizType.WORKFLOW, defId);
            } else {
                skillPrompt = "";
            }
            if (StrUtil.isNotBlank(skillPrompt)) {
                effectiveSystemPrompt = (StrUtil.isBlank(effectiveSystemPrompt) ? "" : effectiveSystemPrompt)
                        + skillPrompt;
            }
        } catch (Exception e) {
            // 技能加载失败不应中断流程执行
            log.warn("加载工作流技能失败: {}", e.getMessage());
        }

        Double temperature = NodeData.toDouble(data.get("temperature"));
        Integer maxTokens = NodeData.toInteger(data.get("maxTokens"));

        Long instanceId = context.getInstance().getInstanceId();
        String bizId = instanceId == null ? null : String.valueOf(instanceId);

        // 多模态消息组装（无图片走纯文本）
        List<LlmMessage> messages = new ArrayList<>();
        if (StrUtil.isNotBlank(effectiveSystemPrompt)) {
            messages.add(LlmMessage.system(effectiveSystemPrompt));
        }
        if (images.isEmpty()) {
            messages.add(LlmMessage.user(userPrompt));
        } else {
            messages.add(LlmMessage.userMultimodal(userPrompt, images));
        }

        LlmResponse response = llmClient.chat(model, messages, temperature, maxTokens,
                Constants.BizType.WORKFLOW, bizId);
        if (response == null || !response.isSuccess()) {
            String reason = response == null ? "无响应" : response.getErrorMsg();
            throw new BusinessException("节点[" + node.getName() + "]调用大模型失败：" + reason);
        }

        context.addTokens(response.getTotalTokens());
        context.setLastModelId(model.getModelId());

        // 结构化输出：解析 JSON + Schema 校验（解析/校验失败 → 节点失败）
        Object output;
        if (StrUtil.isNotBlank(outputSchema)) {
            output = parseAndValidateJson(node, outputSchema, response.getContent());
        } else {
            output = response.getContent();
        }

        context.setNodeOutput(node, output);
        log.debug("大模型节点[{}]执行完成，tokens={}", node.getName(), response.getTotalTokens());
    }

    /** 图片 URL 列表渲染：String[] / List，逐项变量渲染 */
    private List<String> renderImages(WorkflowContext context, Object rawImages) {
        List<String> images = new ArrayList<>();
        if (rawImages instanceof List<?> list) {
            for (Object item : list) {
                if (item == null) {
                    continue;
                }
                String url = context.render(String.valueOf(item).trim());
                if (StrUtil.isNotBlank(url)) {
                    images.add(url);
                }
            }
        } else if (rawImages instanceof String text && StrUtil.isNotBlank(text.trim())) {
            // 单图配置（逗号分隔兼容）
            for (String part : text.split(",")) {
                String url = context.render(part.trim());
                if (StrUtil.isNotBlank(url)) {
                    images.add(url);
                }
            }
        }
        return images;
    }

    /** 解析模型返回的 JSON 并按 Schema 校验（required + 基本类型） */
    private Object parseAndValidateJson(GraphNode node, String schemaJson, String content) {
        String text = StrUtil.trimToEmpty(content);
        // 容错：剥离 markdown 代码块包裹
        if (text.startsWith("```")) {
            int firstLine = text.indexOf('\n');
            int lastFence = text.lastIndexOf("```");
            if (firstLine > 0 && lastFence > firstLine) {
                text = text.substring(firstLine + 1, lastFence).trim();
            }
        }
        Object parsed;
        try {
            parsed = objectMapper.readValue(text, Object.class);
        } catch (Exception e) {
            throw new BusinessException("大模型节点[" + node.getName()
                    + "]结构化输出解析失败（模型未返回合法 JSON）：" + StrUtil.nullToEmpty(e.getMessage()));
        }
        // Schema 校验（宽松：required + string/number/integer/boolean 类型）
        try {
            com.fasterxml.jackson.databind.JsonNode schema = objectMapper.readTree(schemaJson);
            List<String> problems = new ArrayList<>();
            collectSchemaProblems(schema, parsed, "$", problems);
            if (!problems.isEmpty()) {
                throw new BusinessException("大模型节点[" + node.getName()
                        + "]结构化输出不符合 Schema：" + String.join("；", problems));
            }
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            // Schema 本身非法：不阻断（宽松语义），日志记录
            log.warn("大模型节点[{}]outputSchema 非法，跳过校验：{}", node.getName(), e.getMessage());
        }
        return parsed;
    }

    /** 递归校验：required 缺失 + 基本类型不符（路径标注 $、$.field、$.field[0]） */
    private void collectSchemaProblems(com.fasterxml.jackson.databind.JsonNode schema, Object value,
                                       String path, List<String> problems) {
        if (schema == null || !schema.isObject() || value == null) {
            return;
        }
        // required
        com.fasterxml.jackson.databind.JsonNode required = schema.get("required");
        if (required != null && required.isArray() && value instanceof Map<?, ?> map) {
            for (com.fasterxml.jackson.databind.JsonNode field : required) {
                Object v = map.get(field.asText());
                if (v == null) {
                    problems.add(path + " 缺少必填字段 " + field.asText());
                }
            }
        }
        // properties 类型
        com.fasterxml.jackson.databind.JsonNode properties = schema.get("properties");
        if (properties != null && properties.isObject() && value instanceof Map<?, ?> map) {
            properties.fields().forEachRemaining(entry -> {
                String name = entry.getKey();
                Object v = map.get(name);
                if (v == null) {
                    return;
                }
                com.fasterxml.jackson.databind.JsonNode propSchema = properties.get(name);
                String declared = propSchema.path("type").asText("");
                checkType(declared, v, path + "." + name, problems);
                // 嵌套 object / array 递归
                if ("object".equals(declared) && v instanceof Map) {
                    collectSchemaProblems(propSchema, v, path + "." + name, problems);
                } else if ("array".equals(declared) && v instanceof List<?> list) {
                    com.fasterxml.jackson.databind.JsonNode itemSchema = propSchema.get("items");
                    if (itemSchema != null) {
                        for (int i = 0; i < list.size(); i++) {
                            collectSchemaProblems(itemSchema, list.get(i),
                                    path + "." + name + "[" + i + "]", problems);
                        }
                    }
                }
            });
        }
    }

    private void checkType(String declared, Object value, String path, List<String> problems) {
        String mismatch = switch (declared) {
            case "string" -> value instanceof String ? null : "string";
            case "number" -> value instanceof Number ? null : "number";
            case "integer" -> value instanceof Integer || value instanceof Long ? null : "integer";
            case "boolean" -> value instanceof Boolean ? null : "boolean";
            case "object" -> value instanceof Map ? null : "object";
            case "array" -> value instanceof List ? null : "array";
            default -> null;
        };
        if (mismatch != null) {
            problems.add(path + " 类型不符：期望 " + mismatch);
        }
    }
}
