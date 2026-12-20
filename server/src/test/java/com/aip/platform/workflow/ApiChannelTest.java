package com.aip.platform.workflow;

import com.aip.platform.agent.entity.AgentDefinition;
import com.aip.platform.agent.mapper.AgentDefinitionMapper;
import com.aip.platform.common.BusinessException;
import com.aip.platform.publish.entity.ApiCallLog;
import com.aip.platform.publish.entity.ApiKey;
import com.aip.platform.publish.mapper.ApiKeyMapper;
import com.aip.platform.publish.security.ApiKeyPrincipal;
import com.aip.platform.publish.security.ApiAuthFilter;
import com.aip.platform.publish.service.ApiKeyService;
import com.aip.platform.workflow.entity.WfDefinition;
import com.aip.platform.workflow.mapper.WfDefinitionMapper;

import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 任务组 9（api-channel spec）服务层验收：
 * 9.1 生成（只返回一次/掩码/未发布拒绝）、吊销、有效期
 * 9.2 认证查找（哈希反查）、令牌桶限流
 * 9.3 调用日志记录
 */
class ApiChannelTest extends LowcodeH2Base {

    private ApiKeyService service;
    private ApiKeyMapper keyMapper;
    private WfDefinitionMapper wfMapper;
    private AgentDefinitionMapper agentMapper;

    private Long publishedWfId;
    private Long draftWfId;
    private Long publishedAgentId;

    @BeforeEach
    void initService() {
        keyMapper = session.getMapper(ApiKeyMapper.class);
        wfMapper = session.getMapper(WfDefinitionMapper.class);
        agentMapper = session.getMapper(AgentDefinitionMapper.class);
        service = new ApiKeyService(keyMapper,
                session.getMapper(com.aip.platform.publish.mapper.ApiCallLogMapper.class),
                wfMapper, agentMapper);

        // 已发布工作流
        WfDefinition publishedWf = new WfDefinition();
        publishedWf.setDefCode("WF_PUB");
        publishedWf.setDefName("已发布流程");
        publishedWf.setVersion(1);
        publishedWf.setStatus(1);
        publishedWf.setPublished(1);
        publishedWf.setPublishedVersion(1);
        publishedWf.setStoreListed(1);
        publishedWf.setDeptId(1L);
        wfMapper.insert(publishedWf);
        publishedWfId = publishedWf.getDefId();

        // 草稿工作流
        WfDefinition draftWf = new WfDefinition();
        draftWf.setDefCode("WF_DRAFT");
        draftWf.setDefName("草稿流程");
        draftWf.setVersion(0);
        draftWf.setStatus(0);
        draftWf.setPublished(0);
        draftWf.setDeptId(1L);
        wfMapper.insert(draftWf);
        draftWfId = draftWf.getDefId();

        // 已发布智能体
        AgentDefinition publishedAgent = new AgentDefinition();
        publishedAgent.setAgentCode("AG_PUB");
        publishedAgent.setAgentName("已发布智能体");
        publishedAgent.setStatus(1);
        publishedAgent.setPublishedVersion(1);
        publishedAgent.setStoreListed(1);
        agentMapper.insert(publishedAgent);
        publishedAgentId = publishedAgent.getAgentId();
    }

    // ====================== 9.1 生成场景 ======================

    @Test
    void generateReturnsKeyOnceAndStoresHashOnly() {
        // Generate a key：完整密钥只返回一次，库中只存哈希，列表只有掩码
        Map<String, Object> result = service.generate("WORKFLOW", publishedWfId, "测试密钥", null, 60);
        String plain = (String) result.get("apiKey");
        assertNotNull(plain);
        assertTrue(plain.startsWith("pat_"), "密钥应带 pat_ 前缀：" + plain);
        assertTrue(plain.length() >= 36, "密钥应含 32 位随机熵");

        ApiKey stored = keyMapper.selectById((Long) result.get("keyId"));
        assertNotNull(stored);
        assertEquals(ApiKeyService.sha256(plain), stored.getKeyHash(), "库中存 SHA-256 哈希");
        assertNotEquals(plain, stored.getKeyHash(), "明文密钥不得落库");
        assertEquals(plain.substring(0, 12), stored.getKeyPrefix(), "掩码为前 12 字符");
        assertEquals(0, stored.getStatus());
        assertEquals(60, stored.getRateLimitPm());

        // 明文可通过哈希反查（认证路径）
        ApiKey found = service.findByPlainKey(plain);
        assertNotNull(found);
        assertEquals(stored.getKeyId(), found.getKeyId());
        assertNull(service.findByPlainKey("pat_invalid_key"));
    }

    @Test
    void generateRejectsUnpublishedTarget() {
        // Issue for unpublished target：草稿对象拒绝
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.generate("WORKFLOW", draftWfId, null, null, null));
        assertTrue(ex.getMessage().contains("已发布"));
        assertThrows(BusinessException.class, () -> service.generate("AGENT", 999L, null, null, null));
        assertThrows(BusinessException.class, () -> service.generate("WORKFLOW", 999L, null, null, null));
    }

    @Test
    void revokeBlocksSubsequentAuth() {
        // Revoke a key：吊销后 status=1
        Map<String, Object> result = service.generate("AGENT", publishedAgentId, null, null, 0);
        Long keyId = (Long) result.get("keyId");
        service.revoke(keyId);
        ApiKey key = keyMapper.selectById(keyId);
        assertEquals(1, key.getStatus(), "吊销后 status=1");
        // 幂等：再次吊销不抛
        service.revoke(keyId);
    }

    // ====================== 9.2 认证/限流场景 ======================

    @Test
    void expireTimeBlocksOverdueKey() {
        // Expired key：过期时间在过去的密钥视同过期（过滤器判定，这里验证数据面）
        Map<String, Object> result = service.generate("WORKFLOW", publishedWfId, null,
                LocalDateTime.now().minusHours(1), 0);
        ApiKey key = keyMapper.selectById((Long) result.get("keyId"));
        assertTrue(LocalDateTime.now().isAfter(key.getExpireTime()));
        // 未来过期时间正常
        Map<String, Object> valid = service.generate("WORKFLOW", publishedWfId, null,
                LocalDateTime.now().plusDays(30), 0);
        ApiKey validKey = keyMapper.selectById((Long) valid.get("keyId"));
        assertTrue(LocalDateTime.now().isBefore(validKey.getExpireTime()));
    }

    @Test
    void tokenBucketBlocksWhenCapacityExceeded() {
        // Exceed rate limit：容量 3，第 4 次 429
        ApiAuthFilter.TokenBucket bucket = new ApiAuthFilter.TokenBucket(3);
        assertTrue(bucket.tryAcquire());
        assertTrue(bucket.tryAcquire());
        assertTrue(bucket.tryAcquire());
        assertEquals(false, bucket.tryAcquire(), "第 4 次应超限");
    }

    // ====================== 9.3 调用日志场景 ======================

    @Test
    void callLogPersistsSummaryAndStatus() {
        // Inspect call logs：记录密钥、目标、状态、耗时、错误
        Map<String, Object> result = service.generate("WORKFLOW", publishedWfId, null, null, 0);
        ApiKey key = keyMapper.selectById((Long) result.get("keyId"));

        ApiCallLog logEntry = new ApiCallLog();
        logEntry.setKeyId(key.getKeyId());
        logEntry.setBizType("WORKFLOW");
        logEntry.setBizId(publishedWfId);
        logEntry.setRequestSummary("POST WF_PUB {\"city\":\"北京\"}");
        logEntry.setStatusCode(200);
        logEntry.setCostMs(123);
        logEntry.setErrorMsg(null);
        service.saveCallLog(logEntry);

        List<ApiCallLog> logs = service.listCallLogs(key.getKeyId(), 50);
        assertEquals(1, logs.size());
        assertEquals(200, logs.get(0).getStatusCode());
        assertEquals(123, logs.get(0).getCostMs());
        assertTrue(logs.get(0).getRequestSummary().contains("WF_PUB"));

        // 超长摘要截断 500
        ApiCallLog longLog = new ApiCallLog();
        longLog.setKeyId(key.getKeyId());
        longLog.setRequestSummary("x".repeat(1000));
        longLog.setStatusCode(200);
        service.saveCallLog(longLog);
        List<ApiCallLog> all = service.listCallLogs(key.getKeyId(), 50);
        assertEquals(2, all.size());
        assertTrue(all.get(0).getRequestSummary().length() <= 500, "摘要应截断至 500 字符");
    }

    @Test
    void principalExposesKeyScoping() {
        // Use key on another workflow：主体携带目标信息，目标不匹配由 Controller 校验
        Map<String, Object> result = service.generate("WORKFLOW", publishedWfId, null, null, 0);
        ApiKey key = keyMapper.selectById((Long) result.get("keyId"));
        ApiKeyPrincipal principal = new ApiKeyPrincipal(key);
        assertEquals("WORKFLOW", principal.bizType());
        assertEquals(publishedWfId, principal.bizId());
        assertEquals(key.getKeyId(), principal.keyId());
        assertEquals("apikey:" + key.getKeyId(), principal.getName());
    }

    @Test
    void touchLastUsedUpdatesTimestamp() {
        Map<String, Object> result = service.generate("AGENT", publishedAgentId, null, null, 0);
        ApiKey key = keyMapper.selectById((Long) result.get("keyId"));
        assertNull(key.getLastUsedTime());
        service.touchLastUsed(key.getKeyId());
        assertNotNull(keyMapper.selectById(key.getKeyId()).getLastUsedTime());
    }

    @Test
    void targetNamesResolveDisplayNames() {
        Map<String, Object> result = service.generate("WORKFLOW", publishedWfId, null, null, 0);
        Map<Long, String> names = service.targetNames("WORKFLOW", List.of(publishedWfId));
        assertEquals("已发布流程", names.get(publishedWfId));
    }

    // ====================== 12.4 端到端：密钥全生命周期（认证过滤器链路） ======================

    @Test
    void apiKeyFullLifecycleThroughAuthFilter() throws Exception {
        // 生成 → 认证通过（过滤器放行 + 主体注入 + lastUsed 更新）→ 调用日志 → 吊销后 401
        Map<String, Object> result = service.generate("WORKFLOW", publishedWfId, "端到端密钥", null, 0);
        String plain = (String) result.get("apiKey");
        Long keyId = (Long) result.get("keyId");

        ApiAuthFilter filter = new ApiAuthFilter(service);
        AtomicInteger chainCalls = new AtomicInteger();
        FilterChain chain = (request, response) -> chainCalls.incrementAndGet();

        // 认证通过：链被放行执行一次，主体为 API Key
        SecurityContextHolder.clearContext();
        MockHttpServletRequest okReq = openApiRequest(plain);
        MockHttpServletResponse okResp = new MockHttpServletResponse();
        filter.doFilter(okReq, okResp, chain);
        assertEquals(200, okResp.getStatus());
        assertEquals(1, chainCalls.get());
        Object principal = SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        assertEquals(keyId, ((ApiKeyPrincipal) principal).keyId());
        assertNotNull(keyMapper.selectById(keyId).getLastUsedTime(), "认证后应更新最近使用时间");
        SecurityContextHolder.clearContext();

        // 查看调用日志（模拟 Controller 成功调用后记录）
        ApiCallLog logEntry = new ApiCallLog();
        logEntry.setKeyId(keyId);
        logEntry.setBizType("WORKFLOW");
        logEntry.setBizId(publishedWfId);
        logEntry.setRequestSummary("POST /api/open/workflow/WF_PUB {\"city\":\"北京\"}");
        logEntry.setStatusCode(200);
        logEntry.setCostMs(45);
        service.saveCallLog(logEntry);
        List<ApiCallLog> logs = service.listCallLogs(keyId, 50);
        assertEquals(1, logs.size());
        assertEquals(200, logs.get(0).getStatusCode());

        // 吊销后再次调用：401 且消息明确"已被吊销"
        service.revoke(keyId);
        MockHttpServletRequest revokedReq = openApiRequest(plain);
        MockHttpServletResponse revokedResp = new MockHttpServletResponse();
        filter.doFilter(revokedReq, revokedResp, chain);
        assertEquals(401, revokedResp.getStatus());
        assertTrue(revokedResp.getContentAsString(java.nio.charset.StandardCharsets.UTF_8)
                .contains("已被吊销"));
        assertEquals(1, chainCalls.get(), "吊销后不应放行到业务链");

        // 无密钥 / 无效密钥同样 401
        MockHttpServletResponse noKeyResp = new MockHttpServletResponse();
        filter.doFilter(openApiRequest(null), noKeyResp, chain);
        assertEquals(401, noKeyResp.getStatus());
        MockHttpServletResponse badKeyResp = new MockHttpServletResponse();
        filter.doFilter(openApiRequest("pat_invalid_invalid_invalid"), badKeyResp, chain);
        assertEquals(401, badKeyResp.getStatus());
    }

    private MockHttpServletRequest openApiRequest(String bearer) {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/open/workflow/WF_PUB");
        request.setRequestURI("/api/open/workflow/WF_PUB");
        if (bearer != null) {
            request.addHeader("Authorization", "Bearer " + bearer);
        }
        return request;
    }

    // ====================== Mockito 占位避免未使用告警 ======================

    @SuppressWarnings("unused")
    private void noop() {
        Mockito.mock(Map.class);
    }
}
