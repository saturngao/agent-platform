package com.aip.platform.publish.security;

import com.aip.platform.publish.entity.ApiKey;
import lombok.Data;

import java.io.Serializable;
import java.security.Principal;

/**
 * 开放接口认证主体（9.2）
 *
 * <p>由 {@code ApiAuthFilter} 在 Bearer pat_xxx 校验通过后注入 SecurityContext，
 * 开放 Controller 通过 {@code @AuthenticationPrincipal} 拿到密钥与目标对象信息。</p>
 */
@Data
public class ApiKeyPrincipal implements Principal, Serializable {

    private static final long serialVersionUID = 1L;

    private final ApiKey apiKey;

    @Override
    public String getName() {
        return "apikey:" + apiKey.getKeyId();
    }

    public Long keyId() {
        return apiKey.getKeyId();
    }

    public String bizType() {
        return apiKey.getBizType();
    }

    public Long bizId() {
        return apiKey.getBizId();
    }

    public Integer rateLimitPm() {
        return apiKey.getRateLimitPm();
    }
}
