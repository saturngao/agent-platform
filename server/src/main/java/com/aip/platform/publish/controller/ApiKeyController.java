package com.aip.platform.publish.controller;

import com.aip.platform.common.R;
import com.aip.platform.publish.entity.ApiCallLog;
import com.aip.platform.publish.entity.ApiKey;
import com.aip.platform.publish.service.ApiKeyService;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * API 密钥管理端点（9.1/9.2，api-channel spec）
 *
 * <p>权限与 sql/lowcode-upgrade.sql 的菜单权限一致：
 * {@code publish:apikey:list / add / remove}。</p>
 */
@RestController
@RequestMapping("/api/publish/apikey")
@RequiredArgsConstructor
public class ApiKeyController {

    private final ApiKeyService apiKeyService;

    /** 密钥列表（按目标过滤；只展示掩码与元数据，不含哈希） */
    @PreAuthorize("@permissionChecker.has('publish:apikey:list')")
    @GetMapping("/list")
    public R<List<Map<String, Object>>> list(@RequestParam(value = "bizType", required = false) String bizType,
                                             @RequestParam(value = "bizId", required = false) Long bizId) {
        List<ApiKey> keys = apiKeyService.listByTarget(bizType, bizId);
        Map<Long, String> names = apiKeyService.targetNames(bizType,
                keys.stream().map(ApiKey::getBizId).distinct().toList());
        List<Map<String, Object>> rows = keys.stream().map(k -> {
            Map<String, Object> row = new HashMap<>();
            row.put("keyId", k.getKeyId());
            row.put("keyPrefix", k.getKeyPrefix());
            row.put("bizType", k.getBizType());
            row.put("bizId", k.getBizId());
            row.put("bizName", names.getOrDefault(k.getBizId(), null));
            row.put("name", k.getName());
            row.put("expireTime", k.getExpireTime());
            row.put("rateLimitPm", k.getRateLimitPm());
            row.put("status", k.getStatus());
            row.put("lastUsedTime", k.getLastUsedTime());
            row.put("createBy", k.getCreateBy());
            row.put("createTime", k.getCreateTime());
            return row;
        }).toList();
        return R.ok(rows);
    }

    /**
     * 生成密钥：body {bizType, bizId, name?, expireTime?, rateLimitPm?}。
     * 完整密钥只在本次响应中返回一次（apiKey 字段）。
     */
    @PreAuthorize("@permissionChecker.has('publish:apikey:add')")
    @PostMapping("/generate")
    public R<Map<String, Object>> generate(@RequestBody Map<String, Object> body) {
        String bizType = str(body.get("bizType"));
        Long bizId = parseLong(body.get("bizId"));
        LocalDateTime expireTime = parseTime(body.get("expireTime"));
        Integer rateLimitPm = body.get("rateLimitPm") == null
                ? 0 : Integer.parseInt(String.valueOf(body.get("rateLimitPm")));
        return R.ok(apiKeyService.generate(bizType, bizId, str(body.get("name")),
                expireTime, rateLimitPm));
    }

    /** 吊销密钥（幂等） */
    @PreAuthorize("@permissionChecker.has('publish:apikey:remove')")
    @PostMapping("/{keyId}/revoke")
    public R<Void> revoke(@PathVariable("keyId") Long keyId) {
        apiKeyService.revoke(keyId);
        return R.ok();
    }

    /** 某密钥的调用日志（前端日志抽屉，Inspect call logs 场景） */
    @PreAuthorize("@permissionChecker.has('publish:apikey:list')")
    @GetMapping("/{keyId}/logs")
    public R<List<ApiCallLog>> logs(@PathVariable("keyId") Long keyId,
                                    @RequestParam(value = "limit", defaultValue = "50") int limit) {
        return R.ok(apiKeyService.listCallLogs(keyId, limit));
    }

    private String str(Object value) {
        return value == null ? null : String.valueOf(value).trim();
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

    private LocalDateTime parseTime(Object value) {
        if (value == null || String.valueOf(value).isBlank()) {
            return null;
        }
        try {
            return LocalDateTime.parse(String.valueOf(value).trim());
        } catch (Exception e) {
            return null;
        }
    }
}
