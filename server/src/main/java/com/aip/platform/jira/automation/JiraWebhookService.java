package com.aip.platform.jira.automation;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import com.aip.platform.common.BusinessException;
import com.aip.platform.jira.JiraConstants;
import com.aip.platform.jira.entity.JiraIssue;
import com.aip.platform.jira.entity.JiraWebhook;
import com.aip.platform.jira.entity.JiraWebhookLog;
import com.aip.platform.jira.mapper.JiraWebhookLogMapper;
import com.aip.platform.jira.mapper.JiraWebhookMapper;
import com.aip.platform.jira.service.IJiraProjectService;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

/**
 * JIRA Webhook 服务（design D1 automation/ 包）
 *
 * <p>注册/启停/删除；事件发生时以 POST 推送 JSON（事件类型、Issue 编号与变更摘要），
 * 请求头 {@code X-Jira-Signature} 为 HMAC-SHA256(secret, body) 十六进制；
 * 推送异步执行不阻塞主流程，失败按固定次数与间隔重试，结果记入 {@code jira_webhook_log}。</p>
 */
@Slf4j
@Service
public class JiraWebhookService {

    /** 订阅事件白名单（与触发器一致） */
    private static final Set<String> EVENTS = Set.of(
            JiraConstants.TRIGGER_CREATED, JiraConstants.TRIGGER_TRANSITIONED,
            JiraConstants.TRIGGER_ASSIGNED, JiraConstants.TRIGGER_COMMENTED);

    private static final int URL_MAX = 500;
    private static final int PAYLOAD_MAX = 2000;

    private final JiraWebhookMapper webhookMapper;
    private final JiraWebhookLogMapper logMapper;
    private final IJiraProjectService projectService;
    private final ObjectMapper objectMapper;
    private final Executor taskExecutor;
    private final HttpClient httpClient;

    public JiraWebhookService(JiraWebhookMapper webhookMapper,
                              JiraWebhookLogMapper logMapper,
                              IJiraProjectService projectService,
                              ObjectMapper objectMapper,
                              @Qualifier("taskExecutor") Executor taskExecutor) {
        this.webhookMapper = webhookMapper;
        this.logMapper = logMapper;
        this.projectService = projectService;
        this.objectMapper = objectMapper;
        this.taskExecutor = taskExecutor;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    // ==================== 签名 ====================

    /**
     * HMAC-SHA256(secret, body) 十六进制小写（接收方按同算法校验请求来自平台）
     */
    public static String sign(String secret, String body) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec((secret == null ? "" : secret).getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] digest = mac.doFinal((body == null ? "" : body).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (Exception e) {
            throw new BusinessException("Webhook 签名计算失败：" + e.getMessage());
        }
    }

    // ==================== 注册管理 ====================

    /**
     * 项目 webhook 列表
     */
    public List<JiraWebhook> listWebhooks(Long projectId) {
        if (projectId == null) {
            throw new BusinessException("项目ID不能为空");
        }
        projectService.assertProjectVisible(projectId);
        return webhookMapper.selectByProject(projectId);
    }

    /**
     * 投递日志（最近 50 条）
     */
    public List<JiraWebhookLog> listLogs(Long webhookId) {
        if (webhookId == null) {
            throw new BusinessException("Webhook ID 不能为空");
        }
        return logMapper.selectByWebhook(webhookId);
    }

    /**
     * 注册（jira:webhook:edit + 项目管理员）：URL/事件/密钥校验
     */
    public JiraWebhook insertWebhook(JiraWebhook webhook) {
        if (webhook == null || webhook.getProjectId() == null) {
            throw new BusinessException("所属项目不能为空");
        }
        projectService.assertProjectAdmin(webhook.getProjectId());
        validate(webhook);
        webhook.setWebhookId(null);
        if (webhook.getEnabled() == null) {
            webhook.setEnabled(1);
        }
        webhookMapper.insert(webhook);
        return webhook;
    }

    /**
     * 修改（URL/事件/密钥/启停）
     */
    public int updateWebhook(JiraWebhook webhook) {
        if (webhook == null || webhook.getWebhookId() == null) {
            throw new BusinessException("Webhook ID 不能为空");
        }
        JiraWebhook db = webhookMapper.selectById(webhook.getWebhookId());
        if (db == null) {
            throw new BusinessException("Webhook 不存在或已被删除");
        }
        projectService.assertProjectAdmin(db.getProjectId());
        JiraWebhook merged = new JiraWebhook();
        merged.setProjectId(db.getProjectId());
        merged.setUrl(StrUtil.blankToDefault(webhook.getUrl(), db.getUrl()));
        merged.setSecret(webhook.getSecret() != null ? webhook.getSecret() : db.getSecret());
        merged.setEvents(StrUtil.blankToDefault(webhook.getEvents(), db.getEvents()));
        validate(merged);
        webhook.setProjectId(null);
        return webhookMapper.updateById(webhook);
    }

    /**
     * 启停
     */
    public int toggleWebhook(Long webhookId, boolean enabled) {
        JiraWebhook db = requireWebhook(webhookId);
        projectService.assertProjectAdmin(db.getProjectId());
        JiraWebhook patch = new JiraWebhook();
        patch.setWebhookId(webhookId);
        patch.setEnabled(enabled ? 1 : 0);
        return webhookMapper.updateById(patch);
    }

    /**
     * 批量删除
     */
    public int deleteWebhooks(List<Long> ids) {
        if (CollUtil.isEmpty(ids)) {
            throw new BusinessException("请选择要删除的 webhook");
        }
        int n = 0;
        for (Long id : ids) {
            JiraWebhook db = requireWebhook(id);
            projectService.assertProjectAdmin(db.getProjectId());
            n += webhookMapper.deleteById(id);
        }
        return n;
    }

    // ==================== 事件推送 ====================

    /**
     * Issue 事件推送（异步、不阻塞主流程）：订阅该事件且启用的 webhook
     *
     * @param event   CREATED/TRANSITIONED/ASSIGNED/COMMENTED
     * @param summary 变更摘要（如 "待办 → 进行中（看板拖拽）"）
     */
    public void dispatchIssueEvent(Long projectId, String event, JiraIssue issue, String summary) {
        List<JiraWebhook> targets = webhookMapper.selectEnabledByEvent(projectId, event);
        if (CollUtil.isEmpty(targets)) {
            return;
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("event", event);
        payload.put("projectId", projectId);
        payload.put("issueId", issue.getIssueId());
        payload.put("issueNo", issue.getIssueNo());
        payload.put("title", issue.getTitle());
        payload.put("summary", StrUtil.nullToEmpty(summary));
        payload.put("occurredAt", java.time.LocalDateTime.now().toString());
        String body = writeJson(payload);
        for (JiraWebhook webhook : targets) {
            CompletableFuture.runAsync(() -> deliver(webhook, event, body), taskExecutor);
        }
    }

    /**
     * 自动化 WEBHOOK 动作：项目内全部启用 webhook（显式动作不做订阅过滤）
     */
    public void dispatchAutomation(Long projectId, JiraIssue issue, String message) {
        List<JiraWebhook> targets = webhookMapper.selectEnabledByProject(projectId);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("event", JiraConstants.SOURCE_AUTOMATION);
        payload.put("projectId", projectId);
        payload.put("issueId", issue.getIssueId());
        payload.put("issueNo", issue.getIssueNo());
        payload.put("title", issue.getTitle());
        payload.put("summary", StrUtil.nullToEmpty(message));
        payload.put("occurredAt", java.time.LocalDateTime.now().toString());
        String body = writeJson(payload);
        for (JiraWebhook webhook : targets) {
            CompletableFuture.runAsync(() -> deliver(webhook, JiraConstants.SOURCE_AUTOMATION, body), taskExecutor);
        }
    }

    /**
     * 单个 webhook 投递：固定次数重试 + 投递日志
     */
    void deliver(JiraWebhook webhook, String event, String body) {
        String signature = sign(webhook.getSecret(), body);
        String lastError = null;
        int attempts = 0;
        while (attempts < JiraConstants.WEBHOOK_MAX_ATTEMPTS) {
            attempts++;
            try {
                HttpRequest request = HttpRequest.newBuilder(URI.create(webhook.getUrl()))
                        .timeout(Duration.ofSeconds(5))
                        .header("Content-Type", "application/json")
                        .header(JiraConstants.WEBHOOK_EVENT_HEADER, event)
                        .header(JiraConstants.WEBHOOK_SIGNATURE_HEADER, signature)
                        .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                        .build();
                HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
                if (response.statusCode() >= 200 && response.statusCode() < 300) {
                    log.info("[JIRA] webhook 推送成功 webhookId={} event={} status={}",
                            webhook.getWebhookId(), event, response.statusCode());
                    writeLog(webhook.getWebhookId(), event, body, "SUCCESS", attempts - 1, null);
                    return;
                }
                lastError = "HTTP " + response.statusCode();
            } catch (Exception e) {
                lastError = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            }
            log.warn("[JIRA] webhook 推送失败（{}/{}）webhookId={} event={}：{}",
                    attempts, JiraConstants.WEBHOOK_MAX_ATTEMPTS, webhook.getWebhookId(), event, lastError);
            if (attempts < JiraConstants.WEBHOOK_MAX_ATTEMPTS) {
                try {
                    Thread.sleep(JiraConstants.WEBHOOK_RETRY_INTERVAL_MS);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
        // 最终失败记投递日志（spec：按预设次数重试后停止并标记失败）
        log.error("[JIRA] webhook 推送最终失败 webhookId={} event={} 重试 {} 次", webhook.getWebhookId(), event, attempts - 1);
        writeLog(webhook.getWebhookId(), event, body, "FAILED", attempts - 1, lastError);
    }

    /** 写投递日志（payload 存摘要） */
    private void writeLog(Long webhookId, String event, String payload,
                          String status, int retryCount, String lastError) {
        try {
            JiraWebhookLog webhookLog = new JiraWebhookLog();
            webhookLog.setWebhookId(webhookId);
            webhookLog.setEvent(event);
            webhookLog.setPayload(payload != null && payload.length() > PAYLOAD_MAX
                    ? payload.substring(0, PAYLOAD_MAX) : payload);
            webhookLog.setStatus(status);
            webhookLog.setRetryCount(retryCount);
            webhookLog.setLastError(lastError != null && lastError.length() > 500
                    ? lastError.substring(0, 500) : lastError);
            logMapper.insert(webhookLog);
        } catch (Exception e) {
            log.error("[JIRA] webhook 投递日志写入失败 webhookId={}：{}", webhookId, e.getMessage());
        }
    }

    // ==================== 私有辅助 ====================

    private void validate(JiraWebhook webhook) {
        String url = webhook.getUrl();
        if (StrUtil.isBlank(url) || url.length() > URL_MAX) {
            throw new BusinessException("推送地址不合法（长度 1-500）");
        }
        String lower = url.trim().toLowerCase();
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
            throw new BusinessException("推送地址必须以 http:// 或 https:// 开头");
        }
        String events = webhook.getEvents();
        if (StrUtil.isBlank(events)) {
            throw new BusinessException("订阅事件不能为空");
        }
        for (String event : events.split(",")) {
            String t = event.trim().toUpperCase();
            if (!EVENTS.contains(t)) {
                throw new BusinessException("订阅事件不合法：" + t + "（可选 CREATED/TRANSITIONED/ASSIGNED/COMMENTED）");
            }
        }
        if (StrUtil.isNotBlank(webhook.getSecret()) && webhook.getSecret().length() > 100) {
            throw new BusinessException("签名密钥长度不能超过 100");
        }
    }

    private JiraWebhook requireWebhook(Long webhookId) {
        JiraWebhook webhook = webhookMapper.selectById(webhookId);
        if (webhook == null) {
            throw new BusinessException("Webhook 不存在或已被删除");
        }
        return webhook;
    }

    private String writeJson(Map<String, Object> payload) {
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (Exception e) {
            return "{}";
        }
    }
}
