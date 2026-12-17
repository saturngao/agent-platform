package com.aip.platform.publish.service;

import com.aip.platform.agent.entity.AgentDefinition;
import com.aip.platform.agent.mapper.AgentDefinitionMapper;
import com.aip.platform.common.BusinessException;
import com.aip.platform.publish.entity.ApiKey;
import com.aip.platform.publish.entity.ApiCallLog;
import com.aip.platform.publish.mapper.ApiCallLogMapper;
import com.aip.platform.publish.mapper.ApiKeyMapper;
import com.aip.platform.workflow.entity.WfDefinition;
import com.aip.platform.workflow.mapper.WfDefinitionMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * API 密钥服务（9.1，api-channel spec）
 *
 * <ul>
 *   <li>生成：{@code pat_ + 32 位随机}（Base64 URL 无填充，约 43 字符熵），SHA-256 哈希落库，
 *       完整密钥只在生成响应中返回一次；列表只展示 {@code key_prefix} 掩码；</li>
 *   <li>目标约束：只能为「已发布」的工作流 / 智能体签发（Issue for unpublished target 场景）；</li>
 *   <li>吊销：status=1，后续调用 401；</li>
 *   <li>认证查找：按 SHA-256(key) 反查（uk_key_hash 唯一索引）。</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ApiKeyService {

    private final ApiKeyMapper apiKeyMapper;
    private final ApiCallLogMapper callLogMapper;
    private final WfDefinitionMapper wfDefinitionMapper;
    private final AgentDefinitionMapper agentDefinitionMapper;

    private static final SecureRandom RANDOM = new SecureRandom();

    // ====================== 生成 / 吊销 / 列表 ======================

    /**
     * 生成密钥（完整明文仅本次返回）
     *
     * @param bizType    WORKFLOW / AGENT
     * @param bizId      目标对象ID
     * @param name       密钥名称（可空）
     * @param expireTime 过期时间（空=永久）
     * @param rateLimitPm 每分钟调用上限（0=不限）
     * @return {apiKey: 完整密钥, keyId, keyPrefix, ...}
     */
    public Map<String, Object> generate(String bizType, Long bizId, String name,
                                         LocalDateTime expireTime, Integer rateLimitPm) {
        String type = normalizeBizType(bizType);
        requirePublishedTarget(type, bizId);

        byte[] raw = new byte[32];
        RANDOM.nextBytes(raw);
        String plain = ApiKey.KEY_PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
        String hash = sha256(plain);

        ApiKey key = new ApiKey();
        key.setKeyHash(hash);
        key.setKeyPrefix(plain.substring(0, Math.min(12, plain.length())));
        key.setBizType(type);
        key.setBizId(bizId);
        key.setName(name);
        key.setExpireTime(expireTime);
        key.setRateLimitPm(rateLimitPm == null ? 0 : Math.max(0, rateLimitPm));
        key.setStatus(ApiKey.STATUS_ACTIVE);
        apiKeyMapper.insert(key);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("keyId", key.getKeyId());
        result.put("apiKey", plain);
        result.put("keyPrefix", key.getKeyPrefix());
        result.put("bizType", type);
        result.put("bizId", bizId);
        result.put("expireTime", expireTime);
        result.put("rateLimitPm", key.getRateLimitPm());
        return result;
    }

    /** 吊销密钥（幂等：已吊销再吊销不报错） */
    public void revoke(Long keyId) {
        ApiKey key = apiKeyMapper.selectById(keyId);
        if (key == null) {
            throw new BusinessException("密钥不存在");
        }
        ApiKey patch = new ApiKey();
        patch.setKeyId(keyId);
        patch.setStatus(ApiKey.STATUS_REVOKED);
        apiKeyMapper.updateById(patch);
    }

    /** 密钥列表（分页由 Controller 层组装，这里按目标过滤） */
    public List<ApiKey> listByTarget(String bizType, Long bizId) {
        return apiKeyMapper.selectList(new com.baomidou.mybatisplus.core.conditions.query
                .LambdaQueryWrapper<ApiKey>()
                .eq(bizType != null && !bizType.isBlank(), ApiKey::getBizType, normalizeBizType(bizType))
                .eq(bizId != null, ApiKey::getBizId, bizId)
                .orderByDesc(ApiKey::getKeyId));
    }

    /** 目标对象展示名（工作流名/智能体名，列表页显示用） */
    public Map<Long, String> targetNames(String bizType, List<Long> ids) {
        Map<Long, String> names = new HashMap<>();
        if (ids == null || ids.isEmpty()) {
            return names;
        }
        if (ApiKey.BIZ_WORKFLOW.equals(normalizeBizType(bizType))) {
            for (Long id : ids) {
                WfDefinition def = wfDefinitionMapper.selectById(id);
                if (def != null) {
                    names.put(id, def.getDefName());
                }
            }
        } else {
            for (Long id : ids) {
                AgentDefinition agent = agentDefinitionMapper.selectById(id);
                if (agent != null) {
                    names.put(id, agent.getAgentName());
                }
            }
        }
        return names;
    }

    // ====================== 开放接口认证支撑 ======================

    /** 认证用：按明文密钥查有效记录（不含吊销/过期判断，由过滤器分层处理） */
    public ApiKey findByPlainKey(String plainKey) {
        if (plainKey == null || !plainKey.startsWith(ApiKey.KEY_PREFIX)) {
            return null;
        }
        return apiKeyMapper.selectOne(new com.baomidou.mybatisplus.core.conditions.query
                .LambdaQueryWrapper<ApiKey>()
                .eq(ApiKey::getKeyHash, sha256(plainKey)));
    }

    /** 更新最近使用时间（认证成功后异步调用，失败不影响主流程） */
    public void touchLastUsed(Long keyId) {
        try {
            ApiKey patch = new ApiKey();
            patch.setKeyId(keyId);
            patch.setLastUsedTime(LocalDateTime.now());
            apiKeyMapper.updateById(patch);
        } catch (Exception e) {
            log.warn("更新密钥最近使用时间失败 keyId={}: {}", keyId, e.getMessage());
        }
    }

    /** 调用日志（9.3）：入参摘要截断 500 字符 */
    public void saveCallLog(ApiCallLog logEntry) {
        try {
            if (logEntry.getRequestSummary() != null && logEntry.getRequestSummary().length() > 500) {
                logEntry.setRequestSummary(logEntry.getRequestSummary().substring(0, 500));
            }
            callLogMapper.insert(logEntry);
        } catch (Exception e) {
            log.warn("记录调用日志失败: {}", e.getMessage());
        }
    }

    /** 按密钥查调用日志（前端日志抽屉） */
    public List<ApiCallLog> listCallLogs(Long keyId, int limit) {
        return callLogMapper.selectList(new com.baomidou.mybatisplus.core.conditions.query
                .LambdaQueryWrapper<ApiCallLog>()
                .eq(ApiCallLog::getKeyId, keyId)
                .orderByDesc(ApiCallLog::getLogId)
                .last("LIMIT " + Math.max(1, Math.min(200, limit))));
    }

    // ====================== 工具 ======================

    private String normalizeBizType(String bizType) {
        if (bizType == null) {
            throw new BusinessException("目标类型不能为空");
        }
        String t = bizType.trim().toUpperCase();
        if (!ApiKey.BIZ_WORKFLOW.equals(t) && !ApiKey.BIZ_AGENT.equals(t)) {
            throw new BusinessException("目标类型必须是 WORKFLOW 或 AGENT");
        }
        return t;
    }

    /** 只能为已发布对象签发（Issue for unpublished target 拒绝） */
    private void requirePublishedTarget(String bizType, Long bizId) {
        if (bizId == null) {
            throw new BusinessException("目标对象ID不能为空");
        }
        if (ApiKey.BIZ_WORKFLOW.equals(bizType)) {
            WfDefinition def = wfDefinitionMapper.selectById(bizId);
            if (def == null || def.getPublishedVersion() == null) {
                throw new BusinessException("只能为已发布的工作流生成密钥（目标未发布或不存在）");
            }
        } else {
            AgentDefinition agent = agentDefinitionMapper.selectById(bizId);
            if (agent == null || agent.getPublishedVersion() == null) {
                throw new BusinessException("只能为已发布的智能体生成密钥（目标未发布或不存在）");
            }
        }
    }

    public static String sha256(String input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : hash) {
                sb.append(Character.forDigit((b >> 4) & 0xF, 16));
                sb.append(Character.forDigit(b & 0xF, 16));
            }
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 不可用", e);
        }
    }
}
