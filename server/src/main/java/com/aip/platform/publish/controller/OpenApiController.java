package com.aip.platform.publish.controller;

import com.aip.platform.agent.dto.AgentReplyDTO;
import com.aip.platform.agent.entity.AgentDefinition;
import com.aip.platform.agent.mapper.AgentDefinitionMapper;
import com.aip.platform.agent.service.IAgentService;
import com.aip.platform.common.BusinessException;
import com.aip.platform.publish.entity.ApiCallLog;
import com.aip.platform.publish.entity.ApiKey;
import com.aip.platform.publish.security.ApiKeyPrincipal;
import com.aip.platform.publish.service.ApiKeyService;
import com.aip.platform.workflow.entity.WfDefinition;
import com.aip.platform.workflow.mapper.WfDefinitionMapper;
import com.aip.platform.workflow.service.IWfDefinitionService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 开放接口（9.3，api-channel spec）
 *
 * <ul>
 *   <li>{@code POST /api/open/v1/workflow/{defCode}/run}：运行已发布工作流
 *       （入参必填校验 400；执行失败 200 + status=FAILED + errorMsg）；</li>
 *   <li>{@code POST /api/open/v1/agent/{agentCode}/chat}：同步对话
 *       （返回 conversationId / reply / usage）；</li>
 *   <li>{@code POST /api/open/v1/agent/{agentCode}/chat/stream}：SSE 流式对话；</li>
 *   <li>每次调用写 {@code api_call_log}（Call audit log 要求），目标不匹配 403。</li>
 * </ul>
 *
 * <p>鉴权由 {@code ApiAuthFilter} 完成（Bearer pat_xxx → ApiKeyPrincipal），
 * 本 Controller 只做目标匹配 + 业务调用 + 审计。</p>
 */
@RestController
@RequestMapping("/api/open/v1")
@RequiredArgsConstructor
public class OpenApiController {

    private final ApiKeyService apiKeyService;
    private final IWfDefinitionService definitionService;
    private final IAgentService agentService;
    private final WfDefinitionMapper wfDefinitionMapper;
    private final AgentDefinitionMapper agentDefinitionMapper;

    // ====================== 工作流 ======================

    /**
     * 运行已发布工作流：请求体 = 工作流入参（input_schema 定义的 Map）。
     * 返回 {instanceId, status, output, costMs}。
     */
    @PostMapping("/workflow/{defCode}/run")
    public Map<String, Object> runWorkflow(@PathVariable("defCode") String defCode,
                                           @RequestBody(required = false) Map<String, Object> params,
                                           @AuthenticationPrincipal ApiKeyPrincipal principal) {
        long start = System.currentTimeMillis();
        WfDefinition def = resolveWorkflow(defCode);
        checkTarget(principal, ApiKey.BIZ_WORKFLOW, def.getDefId());

        Map<String, Object> paramsSafe = params == null ? Map.of() : params;
        int status = 200;
        String errorMsg = null;
        Map<String, Object> result;
        try {
            validateRequiredInputs(def, paramsSafe);
            result = definitionService.execute(def.getDefId(), paramsSafe, false);
        } catch (BusinessException e) {
            status = 400;
            errorMsg = e.getMessage();
            throw e;
        } catch (Exception e) {
            status = 500;
            errorMsg = e.getMessage();
            throw e;
        } finally {
            saveLog(principal, defCode, paramsSafe, status, start, errorMsg);
        }
        return result;
    }

    // ====================== 智能体 ======================

    /**
     * 同步对话：请求体 {message, conversationId?}。
     * 返回 {conversationId, reply, usage:{tokens, costMs}}。
     */
    @PostMapping("/agent/{agentCode}/chat")
    public Map<String, Object> chat(@PathVariable("agentCode") String agentCode,
                                    @RequestBody Map<String, Object> body,
                                    @AuthenticationPrincipal ApiKeyPrincipal principal) {
        long start = System.currentTimeMillis();
        AgentDefinition agent = resolveAgent(agentCode);
        checkTarget(principal, ApiKey.BIZ_AGENT, agent.getAgentId());

        String message = body == null ? null : String.valueOf(body.get("message"));
        Long conversationId = parseLong(body == null ? null : body.get("conversationId"));
        if (message == null || message.isBlank()) {
            saveLogQuietly(principal, agentCode, body, 400, start, "message 不能为空");
            throw new BusinessException("message 不能为空");
        }

        int status = 200;
        String errorMsg = null;
        try {
            AgentReplyDTO reply = agentService.chat(agent.getAgentId(), conversationId, message);
            Map<String, Object> usage = new LinkedHashMap<>();
            usage.put("tokens", reply.getTokens());
            usage.put("costMs", reply.getCostMs());
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("conversationId", reply.getConversationId());
            result.put("reply", reply.getContent());
            result.put("usage", usage);
            return result;
        } catch (Exception e) {
            status = 500;
            errorMsg = e.getMessage();
            throw e;
        } finally {
            saveLog(principal, agentCode, body, status, start, errorMsg);
        }
    }

    /**
     * 流式对话（SSE）：请求体同 chat；文本增量事件 + 结束事件。
     */
 @PostMapping(value = "/agent/{agentCode}/chat/stream", produces = "text/event-stream;charset=UTF-8")
    public Flux<ServerSentEvent<String>> chatStream(@PathVariable("agentCode") String agentCode,
                                                    @RequestBody Map<String, Object> body,
                                                    @AuthenticationPrincipal ApiKeyPrincipal principal) {
        long start = System.currentTimeMillis();
        AgentDefinition agent = resolveAgent(agentCode);
        checkTarget(principal, ApiKey.BIZ_AGENT, agent.getAgentId());

        String message = body == null ? null : String.valueOf(body.get("message"));
        Long conversationId = parseLong(body == null ? null : body.get("conversationId"));
        if (message == null || message.isBlank()) {
            saveLogQuietly(principal, agentCode, body, 400, start, "message 不能为空");
            throw new BusinessException("message 不能为空");
        }

        final String summary = summarize(body);
        Flux<String> chunks = agentService.chatStream(agent.getAgentId(), conversationId, message);
        return chunks
                .map(chunk -> ServerSentEvent.<String>builder().data(chunk).build())
                .onErrorResume(e -> Flux.just(ServerSentEvent.<String>builder()
                        .data("[ERROR]" + (e.getMessage() == null ? "智能体调用失败" : e.getMessage()))
                        .build()))
                .concatWith(Flux.defer(() -> {
                    saveLogQuietly(principal, agentCode, summary, 200, start, null);
                    return Flux.just(ServerSentEvent.<String>builder().data("[DONE]").build());
                }));
    }

    // ====================== 共用 ======================

    /** 目标匹配（Use key on another workflow → 403）：密钥绑定对象必须与 URL 目标一致 */
    private void checkTarget(ApiKeyPrincipal principal, String bizType, Long bizId) {
        if (principal == null || !bizType.equals(principal.bizType())
                || !bizId.equals(principal.bizId())) {
            throw new org.springframework.security.access.AccessDeniedException(
                    "密钥无权访问该资源（密钥绑定目标与请求对象不一致）");
        }
    }

    private WfDefinition resolveWorkflow(String defCode) {
        WfDefinition def = wfDefinitionMapper.selectOne(new com.baomidou.mybatisplus.core.conditions.query
                .LambdaQueryWrapper<WfDefinition>().eq(WfDefinition::getDefCode, defCode));
        if (def == null) {
            throw new BusinessException("工作流不存在：" + defCode);
        }
        if (def.getPublishedVersion() == null) {
            throw new BusinessException("工作流未发布：" + defCode);
        }
        return def;
    }

    private AgentDefinition resolveAgent(String agentCode) {
        AgentDefinition agent = agentDefinitionMapper.selectOne(
                new com.baomidou.mybatisplus.core.conditions.query
                        .LambdaQueryWrapper<AgentDefinition>().eq(AgentDefinition::getAgentCode, agentCode));
        if (agent == null) {
            throw new BusinessException("智能体不存在：" + agentCode);
        }
        if (agent.getPublishedVersion() == null) {
            throw new BusinessException("智能体未发布：" + agentCode);
        }
        return agent;
    }

    /** 入参必填校验（Invalid input → 400）：input_schema JSON {"required":["x"],...} */
    private void validateRequiredInputs(WfDefinition def, Map<String, Object> params) {
        String schemaJson = def.getInputSchema();
        if (schemaJson == null || schemaJson.isBlank()) {
            return;
        }
        try {
            com.fasterxml.jackson.databind.JsonNode schema =
                    new com.fasterxml.jackson.databind.ObjectMapper().readTree(schemaJson);
            com.fasterxml.jackson.databind.JsonNode required = schema.get("required");
            if (required != null && required.isArray()) {
                for (com.fasterxml.jackson.databind.JsonNode field : required) {
                    String name = field.asText();
                    Object value = params.get(name);
                    if (value == null || String.valueOf(value).isBlank()) {
                        throw new BusinessException("入参缺少必填项：" + name);
                    }
                }
            }
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            // schema 解析失败不阻断调用（旧定义无规范 schema）
        }
    }

    private void saveLog(ApiKeyPrincipal principal, String targetCode, Object body,
                         int status, long start, String errorMsg) {
        ApiCallLog logEntry = new ApiCallLog();
        logEntry.setKeyId(principal.keyId());
        logEntry.setBizType(principal.bizType());
        logEntry.setBizId(principal.bizId());
        logEntry.setRequestSummary("POST " + targetCode + " " + summarize(body));
        logEntry.setStatusCode(status);
        logEntry.setCostMs((int) (System.currentTimeMillis() - start));
        logEntry.setErrorMsg(errorMsg);
        apiKeyService.saveCallLog(logEntry);
    }

    private void saveLogQuietly(ApiKeyPrincipal principal, String targetCode, Object body,
                                int status, long start, String errorMsg) {
        try {
            saveLog(principal, targetCode, body, status, start, errorMsg);
        } catch (Exception ignored) {
            // 审计失败不影响主流程
        }
    }

    private String summarize(Object body) {
        if (body == null) {
            return "{}";
        }
        String text = String.valueOf(body);
        return text.length() > 500 ? text.substring(0, 500) : text;
    }

    private Long parseLong(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Number number) {
            return number.longValue();
        }
        try {
            return Long.valueOf(String.valueOf(value).trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
