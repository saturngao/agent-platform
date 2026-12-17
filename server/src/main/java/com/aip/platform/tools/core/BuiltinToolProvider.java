package com.aip.platform.tools.core;

import cn.hutool.core.util.StrUtil;
import com.aip.platform.common.BusinessException;
import com.aip.platform.knowledge.service.IKnowledgeSearchService;
import com.aip.platform.tools.entity.ToolDefinition;
import com.aip.platform.tools.mapper.ToolDefinitionMapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 内置工具 provider（6.2，registry spec: Builtin knowledge search tool）
 *
 * <p>内置工具按 {@code toolCode} 识别（refId 不用）：{@code knowledge_search}
 * ——知识库检索，入参 {@code query}（必填）与 {@code baseIds}（可选，逗号分隔/数组），
 * 返回按检索排序的片段文本。</p>
 *
 * <p>启动时自种子：tool_definition 无 {@code knowledge_search} 记录则插入（幂等）。</p>
 */
@Slf4j
@Component
public class BuiltinToolProvider implements ToolProvider {

    /** 内置知识库检索工具编码 */
    public static final String CODE_KNOWLEDGE_SEARCH = "knowledge_search";

    private final IKnowledgeSearchService knowledgeSearch;
    private final ToolDefinitionMapper toolMapper;
    private final ObjectMapper objectMapper;

    public BuiltinToolProvider(IKnowledgeSearchService knowledgeSearch,
                               ToolDefinitionMapper toolMapper,
                               ObjectMapper objectMapper) {
        this.knowledgeSearch = knowledgeSearch;
        this.toolMapper = toolMapper;
        this.objectMapper = objectMapper;
    }

    /** 启动自种子：内置工具无记录则注册（幂等，已存在/已停用不动） */
    @PostConstruct
    public void ensureSeeded() {
        try {
            ToolDefinition exists = selectByCode(CODE_KNOWLEDGE_SEARCH);
            if (exists == null) {
                ToolDefinition tool = new ToolDefinition();
                tool.setToolCode(CODE_KNOWLEDGE_SEARCH);
                tool.setToolName("知识库检索");
                tool.setToolType(ToolDefinition.TYPE_BUILTIN);
                tool.setDescription("按关键词检索用户上传的文档知识库，返回最相关的片段文本");
                tool.setIcon("🔍");
                tool.setInputSchema("{\"type\":\"object\",\"required\":[\"query\"],"
                        + "\"properties\":{\"query\":{\"type\":\"string\",\"description\":\"检索关键词\"},"
                        + "\"baseIds\":{\"type\":\"string\",\"description\":\"知识库ID列表（逗号分隔，可选，"
                        + "不传检索用户可见的全部知识库）\"}}}");
                tool.setOutputDesc("检索到的片段文本（含来源标注）");
                tool.setStatus(ToolDefinition.STATUS_ENABLED);
                tool.setDeptId(null); // 内置工具全局可用（部门过滤跳过 null dept）
                toolMapper.insert(tool);
                log.info("内置知识库检索工具已注册 toolId={}", tool.getToolId());
            }
        } catch (Exception e) {
            log.warn("内置工具种子注册失败（不影响启动）：{}", e.getMessage());
        }
    }

    @Override
    public String toolType() {
        return ToolDefinition.TYPE_BUILTIN;
    }

    @Override
    public ToolHandle resolve(ToolDefinition tool) {
        String code = StrUtil.nullToEmpty(tool.getToolCode()).trim();
        if (!CODE_KNOWLEDGE_SEARCH.equals(code)) {
            throw new BusinessException("未知的内置工具：" + code);
        }
        return new KnowledgeSearchHandle(knowledgeSearch, objectMapper);
    }

    private ToolDefinition selectByCode(String toolCode) {
        return toolMapper.selectOne(new com.baomidou.mybatisplus.core.conditions.query
                .LambdaQueryWrapper<ToolDefinition>().eq(ToolDefinition::getToolCode, toolCode));
    }

    /** 知识库检索工具（6.2：query 必填、baseIds 可选） */
    static class KnowledgeSearchHandle implements ToolHandle {

        private static final int MAX_CONTEXT_CHARS = 4000;

        private final IKnowledgeSearchService knowledgeSearch;
        private final ObjectMapper objectMapper;

        KnowledgeSearchHandle(IKnowledgeSearchService knowledgeSearch, ObjectMapper objectMapper) {
            this.knowledgeSearch = knowledgeSearch;
            this.objectMapper = objectMapper;
        }

        @Override
        public String name() {
            return CODE_KNOWLEDGE_SEARCH;
        }

        @Override
        public String description() {
            return "按关键词检索用户上传的文档知识库，返回最相关的片段文本";
        }

        @Override
        public String jsonSchema() {
            return "{\"type\":\"object\",\"required\":[\"query\"],"
                    + "\"properties\":{\"query\":{\"type\":\"string\",\"description\":\"检索关键词\"},"
                    + "\"baseIds\":{\"type\":\"string\",\"description\":\"知识库ID列表（逗号分隔，可选）\"}}}";
        }

        @Override
        public String originalRef() {
            return CODE_KNOWLEDGE_SEARCH;
        }

        @Override
        public String execute(String argsJson) {
            String query;
            List<Long> baseIds = new ArrayList<>();
            try {
                JsonNode args = objectMapper.readTree(argsJson == null || argsJson.isBlank()
                        ? "{}" : argsJson);
                query = args.path("query").asText("");
                JsonNode baseIdsNode = args.get("baseIds");
                if (baseIdsNode != null && !baseIdsNode.isNull()) {
                    if (baseIdsNode.isArray()) {
                        for (JsonNode id : baseIdsNode) {
                            addBaseId(baseIds, id.asText());
                        }
                    } else {
                        for (String part : baseIdsNode.asText().split("[,，\\s]+")) {
                            addBaseId(baseIds, part);
                        }
                    }
                }
            } catch (Exception e) {
                throw new BusinessException("知识库检索参数解析失败：" + e.getMessage());
            }
            if (StrUtil.isBlank(query)) {
                throw new BusinessException("知识库检索参数 query 必填");
            }
            try {
                String context = knowledgeSearch.buildContext(
                        baseIds.isEmpty() ? null : baseIds, query, null, MAX_CONTEXT_CHARS);
                return "{\"query\":\"" + escape(query) + "\",\"context\":"
                        + (context == null ? "\"\"" : objectMapper.valueToTree(context).toString()) + "}";
            } catch (BusinessException e) {
                throw e;
            } catch (Exception e) {
                throw new BusinessException("知识库检索失败：" + e.getMessage());
            }
        }

        private void addBaseId(List<Long> target, String text) {
            try {
                long id = Long.parseLong(text.trim());
                if (id > 0) {
                    target.add(id);
                }
            } catch (NumberFormatException ignored) {
                // 忽略非法项
            }
        }

        private String escape(String text) {
            return objectMapper.valueToTree(text == null ? "" : text).toString().replaceAll("^\"|\"$", "");
        }
    }
}
