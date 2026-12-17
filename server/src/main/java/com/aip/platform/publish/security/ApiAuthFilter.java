package com.aip.platform.publish.security;

import cn.hutool.core.util.StrUtil;
import com.aip.platform.publish.entity.ApiKey;
import com.aip.platform.publish.service.ApiKeyService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 开放接口认证过滤器（9.2，api-channel spec）
 *
 * <p>仅处理 {@code /api/open/**}：解析 {@code Authorization: Bearer pat_xxx}，
 * SHA-256 哈希反查密钥，分层校验（吊销/过期 401），通过后注入 {@link ApiKeyPrincipal}；
 * 内存令牌桶按密钥限流（超限 429）。其它路径直接放行（由 JWT 过滤器接管）。</p>
 *
 * <p>失败响应统一为 JSON（与 R 结构一致），Filter 阶段异常不走 GlobalExceptionHandler。</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ApiAuthFilter extends OncePerRequestFilter {

    private static final String AUTH_HEADER = "Authorization";
    private static final String BEARER = "Bearer ";
    private static final String OPEN_PREFIX = "/api/open/";

    private final ApiKeyService apiKeyService;

    /** 令牌桶：keyId -> 桶（窗口 60s；生产多实例可换 Redis，此处单机内存实现） */
    private final Map<Long, TokenBucket> buckets = new ConcurrentHashMap<>();

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith(OPEN_PREFIX);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String uri = request.getRequestURI();
        String plain = resolveBearer(request);
        if (StrUtil.isBlank(plain)) {
            writeError(response, HttpServletResponse.SC_UNAUTHORIZED, "缺少 API 密钥，请携带 Authorization: Bearer pat_xxx");
            return;
        }

        ApiKey key = apiKeyService.findByPlainKey(plain);
        if (key == null) {
            writeError(response, HttpServletResponse.SC_UNAUTHORIZED, "API 密钥无效");
            return;
        }
        if (key.getStatus() != null && key.getStatus() == ApiKey.STATUS_REVOKED) {
            writeError(response, HttpServletResponse.SC_UNAUTHORIZED, "API 密钥已被吊销");
            return;
        }
        if (key.getExpireTime() != null && LocalDateTime.now().isAfter(key.getExpireTime())) {
            writeError(response, HttpServletResponse.SC_UNAUTHORIZED, "API 密钥已过期");
            return;
        }

        // 限流（429）：0 = 不限
        Integer limitPm = key.getRateLimitPm();
        if (limitPm != null && limitPm > 0) {
            TokenBucket bucket = buckets.computeIfAbsent(key.getKeyId(), id -> new TokenBucket(limitPm));
            if (!bucket.tryAcquire()) {
                writeError(response, 429, "调用频率超限（每分钟上限 " + limitPm + " 次），请稍后重试");
                return;
            }
        }

        ApiKeyPrincipal principal = new ApiKeyPrincipal(key);
        UsernamePasswordAuthenticationToken authentication = new UsernamePasswordAuthenticationToken(
                principal, null, List.of(new SimpleGrantedAuthority("ROLE_API_KEY")));
        SecurityContextHolder.getContext().setAuthentication(authentication);
        apiKeyService.touchLastUsed(key.getKeyId());
        log.debug("开放接口认证通过 keyId={} {} {}", key.getKeyId(), request.getMethod(), uri);
        filterChain.doFilter(request, response);
    }

    private String resolveBearer(HttpServletRequest request) {
        String header = request.getHeader(AUTH_HEADER);
        if (StrUtil.isNotBlank(header) && header.startsWith(BEARER)) {
            return header.substring(BEARER.length()).trim();
        }
        return null;
    }

    private void writeError(HttpServletResponse response, int status, String msg) throws IOException {
        response.setStatus(status);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write("{\"code\":" + status + ",\"msg\":\"" + msg + "\",\"data\":null}");
        response.getWriter().flush();
    }

    /** 简单固定窗口令牌桶（每分钟重置；并发安全由 synchronized 保证；供测试复用） */
    public static final class TokenBucket {
        private final int capacity;
        private long windowStart;
        private int used;

        public TokenBucket(int capacity) {
            this.capacity = capacity;
            this.windowStart = System.currentTimeMillis();
        }

        public synchronized boolean tryAcquire() {
            long now = System.currentTimeMillis();
            if (now - windowStart >= 60_000) {
                windowStart = now;
                used = 0;
            }
            if (used >= capacity) {
                return false;
            }
            used++;
            return true;
        }
    }
}
