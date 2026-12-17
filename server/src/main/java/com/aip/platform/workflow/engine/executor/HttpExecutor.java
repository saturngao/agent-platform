package com.aip.platform.workflow.engine.executor;

import cn.hutool.core.util.StrUtil;
import com.aip.platform.common.BusinessException;
import com.aip.platform.workflow.dto.GraphNode;
import com.aip.platform.workflow.engine.NodeData;
import com.aip.platform.workflow.engine.NodeExecutor;
import com.aip.platform.workflow.engine.NodeType;
import com.aip.platform.workflow.engine.WorkflowContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.Locale;
import java.util.Map;

/**
 * HTTP 请求节点执行器（4.10 增强，node-library spec: HTTP node）
 *
 * <p>data 约定：method（默认 GET）、url（支持变量渲染）、headers（Map）、body（支持变量渲染）、
 * outputVar；增强字段：</p>
 * <ul>
 *   <li>{@code authType}：{@code none}（默认）/ {@code bearer} / {@code apiKey} / {@code basic}</li>
 *   <li>{@code authToken}：令牌（渲染）</li>
 *   <li>{@code apiKeyHeader}：apiKey 模式自定义头名（默认 {@code X-Api-Key}）</li>
 *   <li>{@code username}/{@code password}：basic 模式凭证（渲染）</li>
 *   <li>{@code timeoutMs}：节点级请求超时（默认 30s，上限 10 分钟）</li>
 * </ul>
 *
 * <p>响应体优先按 JSON 解析，解析失败则按纯文本写入上下文；非 2xx → 节点失败（含状态码与截断响应体）。</p>
 */
@Slf4j
@Component
public class HttpExecutor implements NodeExecutor {

    private static final int DEFAULT_TIMEOUT_SECONDS = 30;
    private static final int MAX_TIMEOUT_SECONDS = 600;

    private final ObjectMapper objectMapper;

    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    public HttpExecutor(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    public String getType() {
        return NodeType.HTTP.getCode();
    }

    @Override
    public void execute(GraphNode node, WorkflowContext context) {
        Map<String, Object> data = NodeData.of(node);
        String method = NodeData.str(data.get("method")).toUpperCase(Locale.ROOT);
        if (method.isEmpty()) {
            method = "GET";
        }
        String url = context.render(NodeData.str(data.get("url")));
        if (StrUtil.isBlank(url)) {
            throw new BusinessException("HTTP节点[" + node.getName() + "]未配置 url");
        }
        String body = context.render(NodeData.str(data.get("body")));

        try {
            HttpRequest.Builder builder = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(requestTimeout(data));
            Object headers = data.get("headers");
            if (headers instanceof Map<?, ?> map) {
                for (Map.Entry<?, ?> entry : map.entrySet()) {
                    builder.header(String.valueOf(entry.getKey()), NodeData.str(entry.getValue()));
                }
            }
            applyAuth(node, context, data, builder);

            if ("GET".equals(method) || "DELETE".equals(method)) {
                builder.method(method, HttpRequest.BodyPublishers.noBody());
            } else {
                builder.method(method, HttpRequest.BodyPublishers.ofString(
                        body == null ? "" : body, StandardCharsets.UTF_8));
            }

            HttpResponse<String> response = httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() >= 400) {
                throw new BusinessException("HTTP节点[" + node.getName() + "]请求失败：HTTP "
                        + response.statusCode() + " " + truncate(response.body()));
            }
            context.setNodeOutput(node, parseBody(response.body()));
            log.debug("HTTP节点[{}]执行完成，status={}", node.getName(), response.statusCode());
        } catch (BusinessException e) {
            throw e;
        } catch (java.io.IOException e) {
            if (e.getCause() instanceof java.net.http.HttpTimeoutException
                    || e instanceof java.net.http.HttpTimeoutException) {
                throw new BusinessException("HTTP节点[" + node.getName() + "]请求超时");
            }
            throw new BusinessException("HTTP节点[" + node.getName() + "]调用异常：" + e.getMessage());
        } catch (Exception e) {
            throw new BusinessException("HTTP节点[" + node.getName() + "]调用异常：" + e.getMessage());
        }
    }

    /** 请求超时：节点配置 timeoutMs（钳制 1s~600s），默认 30s */
    private Duration requestTimeout(Map<String, Object> data) {
        Integer timeoutMs = NodeData.toInteger(data.get("timeoutMs"));
        long seconds = DEFAULT_TIMEOUT_SECONDS;
        if (timeoutMs != null && timeoutMs > 0) {
            seconds = Math.max(1, Math.min(MAX_TIMEOUT_SECONDS, timeoutMs / 1000));
        }
        return Duration.ofSeconds(seconds);
    }

    /** 认证注入：bearer / apiKey（自定义头名）/ basic（Base64 凭证） */
    private void applyAuth(GraphNode node, WorkflowContext context, Map<String, Object> data,
                           HttpRequest.Builder builder) {
        String authType = NodeData.str(data.get("authType")).toLowerCase(Locale.ROOT);
        if (authType.isEmpty() || "none".equals(authType)) {
            return;
        }
        switch (authType) {
            case "bearer" -> {
                String token = context.render(NodeData.str(data.get("authToken")));
                if (StrUtil.isBlank(token)) {
                    throw new BusinessException("HTTP节点[" + node.getName()
                            + "]认证方式为 bearer 但未配置 authToken");
                }
                builder.header("Authorization", "Bearer " + token);
            }
            case "apikey" -> {
                String key = context.render(NodeData.str(data.get("authToken")));
                if (StrUtil.isBlank(key)) {
                    throw new BusinessException("HTTP节点[" + node.getName()
                            + "]认证方式为 apiKey 但未配置 authToken");
                }
                String headerName = NodeData.str(data.get("apiKeyHeader"));
                if (headerName.isEmpty()) {
                    headerName = "X-Api-Key";
                }
                builder.header(headerName, key);
            }
            case "basic" -> {
                String username = context.render(NodeData.str(data.get("username")));
                String password = context.render(NodeData.str(data.get("password")));
                String credentials = Base64.getEncoder()
                        .encodeToString((username + ":" + password).getBytes(StandardCharsets.UTF_8));
                builder.header("Authorization", "Basic " + credentials);
            }
            default -> throw new BusinessException("HTTP节点[" + node.getName()
                    + "]不支持的认证方式：" + authType + "（可选 bearer/apiKey/basic/none）");
        }
    }

    /** 错误信息截断，避免超长响应体写入 error_msg */
    private String truncate(String text) {
        if (text == null) {
            return "";
        }
        return text.length() <= 500 ? text : text.substring(0, 500) + "...";
    }

    /** 响应体解析：能解析成 JSON 就返回对象，否则返回原始文本 */
    private Object parseBody(String body) {
        if (StrUtil.isBlank(body)) {
            return "";
        }
        try {
            return objectMapper.readValue(body, Object.class);
        } catch (Exception ignored) {
            return body;
        }
    }
}
