package com.aip.platform.tools.core;

import cn.hutool.core.util.StrUtil;
import com.aip.platform.common.BusinessException;
import com.aip.platform.tools.entity.ToolDefinition;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 自定义 HTTP 插件 provider（6.5，registry spec: Custom HTTP plugin）
 *
 * <p>{@code config_json} 结构：</p>
 * <pre>{@code
 * {
 *   "method": "GET",                  // 默认 GET
 *   "url": "https://api.example.com/weather/{city}",  // {var} 路径变量替换
 *   "headers": {"X-Token": "..."},     // 常量请求头
 *   "auth": {"type":"bearer|apiKey|basic|none", "token":"...", "headerName":"X-Api-Key", "username":"...", "password":"..."},
 *   "params": [{"name":"city","in":"path|query|body|header","required":true,"type":"string","description":"..."}],
 *   "extractPath": "data.temp",        // 响应提取路径（缺省返回整个响应体）
 *   "timeoutMs": 30000
 * }
 * }</pre>
 *
 * <p>执行：args 按参数映射进 path/query/body/header → 请求 → extractPath 提取。
 * 非 2xx → 工具失败（含状态码与截断响应体）。</p>
 */
@Slf4j
@Component
public class HttpPluginToolProvider implements ToolProvider {

    private static final Pattern PATH_VAR = Pattern.compile("\\{([A-Za-z0-9_]+)}");
    private static final int DEFAULT_TIMEOUT_MS = 30_000;
    private static final int MAX_TIMEOUT_MS = 600_000;

    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    private final ObjectMapper objectMapper;

    public HttpPluginToolProvider(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    public String toolType() {
        return ToolDefinition.TYPE_CUSTOM_HTTP;
    }

    @Override
    public ToolHandle resolve(ToolDefinition tool) {
        JsonNode config;
        try {
            config = objectMapper.readTree(StrUtil.blankToDefault(tool.getConfigJson(), "{}"));
        } catch (Exception e) {
            throw new BusinessException("HTTP 插件[" + tool.getToolName() + "]配置解析失败：" + e.getMessage());
        }
        return new HttpPluginHandle(tool, config, httpClient, objectMapper);
    }

    /** HTTP 插件执行 */
    static class HttpPluginHandle implements ToolHandle {

        private final ToolDefinition tool;
        private final JsonNode config;
        private final HttpClient httpClient;
        private final ObjectMapper objectMapper;

        HttpPluginHandle(ToolDefinition tool, JsonNode config, HttpClient httpClient,
                         ObjectMapper objectMapper) {
            this.tool = tool;
            this.config = config;
            this.httpClient = httpClient;
            this.objectMapper = objectMapper;
        }

        @Override
        public String name() {
            return ToolNameSanitizer.sanitize(StrUtil.blankToDefault(tool.getToolCode(), "http_tool"));
        }

        @Override
        public String description() {
            return StrUtil.blankToDefault(tool.getDescription(), "调用 HTTP 接口 " + method() + " " + rawUrl());
        }

        @Override
        public String jsonSchema() {
            // Schema 由 params 声明生成
            StringBuilder schema = new StringBuilder("{\"type\":\"object\",\"properties\":{");
            JsonNode params = config.path("params");
            boolean first = true;
            if (params.isArray()) {
                for (JsonNode param : params) {
                    String pname = param.path("name").asText("");
                    if (pname.isEmpty()) {
                        continue;
                    }
                    if (!first) {
                        schema.append(',');
                    }
                    first = false;
                    schema.append('\"').append(pname).append("\":{\"type\":\"")
                            .append(param.path("type").asText("string")).append('\"');
                    String desc = param.path("description").asText("");
                    if (!desc.isEmpty()) {
                        schema.append(",\"description\":\"").append(desc.replace("\"", "'")).append('\"');
                    }
                    schema.append('}');
                }
            }
            schema.append("},\"required\":[");
            boolean firstRequired = true;
            if (params.isArray()) {
                for (JsonNode param : params) {
                    if (param.path("required").asBoolean(false)) {
                        if (!firstRequired) {
                            schema.append(',');
                        }
                        firstRequired = false;
                        schema.append('\"').append(param.path("name").asText()).append('\"');
                    }
                }
            }
            schema.append("]}");
            return schema.toString();
        }

        @Override
        public String originalRef() {
            return "http:" + tool.getToolId();
        }

        @Override
        public String execute(String argsJson) {
            JsonNode args;
            try {
                args = objectMapper.readTree(StrUtil.blankToDefault(argsJson, "{}"));
            } catch (Exception e) {
                throw new BusinessException("HTTP 插件入参解析失败：" + e.getMessage());
            }

            // 1. 路径变量替换：URL 中 {var} → 实参
            String url = rawUrl();
            Matcher matcher = PATH_VAR.matcher(url);
            StringBuilder resolvedUrl = new StringBuilder();
            Map<String, String> pendingPathVars = new LinkedHashMap<>();
            while (matcher.find()) {
                pendingPathVars.put(matcher.group(1), matcher.group(0));
            }
            for (Map.Entry<String, String> entry : pendingPathVars.entrySet()) {
                String value = args.path(entry.getKey()).asText("");
                if (value.isEmpty()) {
                    throw new BusinessException("HTTP 插件缺少路径参数：" + entry.getKey());
                }
                url = url.replace(entry.getValue(), urlEncode(value));
            }
            resolvedUrl.setLength(0);
            resolvedUrl.append(url);

            // 2. 参数映射：query / body / header
            StringBuilder query = new StringBuilder();
            Map<String, Object> bodyMap = new LinkedHashMap<>();
            HttpRequest.Builder builder = HttpRequest.newBuilder().timeout(timeout());
            // 常量请求头
            JsonNode headers = config.path("headers");
            if (headers.isObject()) {
                headers.fields().forEachRemaining(entry ->
                        builder.header(entry.getKey(), entry.getValue().asText()));
            }
            JsonNode params = config.path("params");
            if (params.isArray()) {
                for (JsonNode param : params) {
                    String pname = param.path("name").asText("");
                    String in = param.path("in").asText("query");
                    if (pname.isEmpty() || !args.has(pname)) {
                        continue;
                    }
                    JsonNode value = args.get(pname);
                    switch (in) {
                        case "query" -> {
                            if (query.length() == 0 && !resolvedUrl.toString().contains("?")) {
                                query.append('?');
                            } else if (query.length() > 0) {
                                query.append('&');
                            }
                            query.append(pname).append('=').append(urlEncode(value.asText()));
                        }
                        case "body" -> bodyMap.put(pname, value);
                        case "header" -> builder.header(pname, value.asText());
                        case "path" -> {
                            // 已在路径替换中处理
                        }
                        default -> log.debug("未知参数位置 {}，忽略", in);
                    }
                }
            }
            try {
                builder.uri(URI.create(query.length() > 0
                        ? resolvedUrl + query.toString() : resolvedUrl.toString()));
            } catch (IllegalArgumentException e) {
                throw new BusinessException("HTTP 插件 URL 不合法：" + resolvedUrl);
            }

            // 3. 认证
            applyAuth(builder);

            // 4. 发请求
            String method = method().toUpperCase();
            String bodyJson = bodyMap.isEmpty() ? null : writeJson(bodyMap);
            try {
                if ("GET".equals(method) || "DELETE".equals(method)) {
                    builder.method(method, HttpRequest.BodyPublishers.noBody());
                } else if (bodyJson != null) {
                    builder.header("Content-Type", "application/json");
                    builder.method(method, HttpRequest.BodyPublishers.ofString(bodyJson, StandardCharsets.UTF_8));
                } else {
                    builder.method(method, HttpRequest.BodyPublishers.noBody());
                }
                HttpResponse<String> response = httpClient.send(builder.build(),
                        HttpResponse.BodyHandlers.ofString());
                if (response.statusCode() >= 400) {
                    throw new BusinessException("HTTP 插件[" + tool.getToolName() + "]请求失败：HTTP "
                            + response.statusCode() + " " + truncate(response.body()));
                }
                return extract(response.body());
            } catch (BusinessException e) {
                throw e;
            } catch (IOException e) {
                throw new BusinessException("HTTP 插件[" + tool.getToolName() + "]调用异常："
                        + StrUtil.nullToDefault(e.getMessage(), "网络错误"));
            } catch (Exception e) {
                throw new BusinessException("HTTP 插件[" + tool.getToolName() + "]调用异常：" + e.getMessage());
            }
        }

        // ---------- 配置读取 ----------

        private String method() {
            return config.path("method").asText("GET");
        }

        private String rawUrl() {
            String url = config.path("url").asText("");
            if (StrUtil.isBlank(url)) {
                throw new BusinessException("HTTP 插件[" + tool.getToolName() + "]未配置 url");
            }
            return url;
        }

        private Duration timeout() {
            int timeoutMs = config.path("timeoutMs").asInt(DEFAULT_TIMEOUT_MS);
            return Duration.ofMillis(Math.max(1000, Math.min(MAX_TIMEOUT_MS, timeoutMs)));
        }

        private void applyAuth(HttpRequest.Builder builder) {
            JsonNode auth = config.path("auth");
            if (!auth.isObject()) {
                return;
            }
            String type = auth.path("type").asText("none");
            switch (type) {
                case "bearer" -> builder.header("Authorization", "Bearer " + auth.path("token").asText());
                case "apiKey" -> builder.header(
                        StrUtil.blankToDefault(auth.path("headerName").asText(), "X-Api-Key"),
                        auth.path("token").asText());
                case "basic" -> builder.header("Authorization", "Basic " + Base64.getEncoder()
                        .encodeToString((auth.path("username").asText() + ":" + auth.path("password").asText())
                                .getBytes(StandardCharsets.UTF_8)));
                default -> {
                    // none：无认证
                }
            }
        }

        // ---------- 结果提取 ----------

        /** extractPath 提取：合法 JSON 按路径下钻；非 JSON 原样返回 */
        private String extract(String responseBody) {
            if (StrUtil.isBlank(responseBody)) {
                return "{}";
            }
            String extractPath = config.path("extractPath").asText("");
            if (StrUtil.isBlank(extractPath)) {
                return tryJson(responseBody);
            }
            try {
                JsonNode root = objectMapper.readTree(responseBody);
                JsonNode current = root;
                for (String part : extractPath.split("\\.")) {
                    if (current == null) {
                        break;
                    }
                    current = current.path(part);
                }
                if (current == null || current.isMissingNode()) {
                    return objectMapper.valueToTree(Map.of("extracted", "",
                            "path", extractPath)).toString();
                }
                return current.toString();
            } catch (Exception e) {
                // 非 JSON 响应：原样返回
                return tryJson(responseBody);
            }
        }

        private String tryJson(String text) {
            try {
                objectMapper.readTree(text);
                return text;
            } catch (Exception ignored) {
                return objectMapper.valueToTree(text).toString();
            }
        }

        private String writeJson(Object value) {
            try {
                return objectMapper.writeValueAsString(value);
            } catch (Exception e) {
                throw new BusinessException("HTTP 插件请求体序列化失败：" + e.getMessage());
            }
        }

        private String urlEncode(String value) {
            return java.net.URLEncoder.encode(value, StandardCharsets.UTF_8);
        }

        private String truncate(String text) {
            if (text == null) {
                return "";
            }
            return text.length() <= 500 ? text : text.substring(0, 500) + "...";
        }
    }
}