package com.aip.platform.jira.workflow;

import com.aip.platform.jira.JiraConstants;
import com.aip.platform.jira.automation.JiraWebhookService;
import com.aip.platform.jira.entity.JiraIssue;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Webhook 签名与推送测试（spec workflow-automation：签名校验 / 推送失败重试）
 *
 * <p>本地起临时 HTTP 接收端：先验证 HMAC-SHA256 签名头正确且可被密钥校验，
 * 再返回 500 观察固定次数重试与投递日志。</p>
 */
class JiraWebhookSignTest extends JiraWorkflowH2Base {

    private HttpServer server;
    private final AtomicInteger hits = new AtomicInteger();
    private final List<String> receivedBodies = java.util.Collections.synchronizedList(new java.util.ArrayList<>());
    private final List<String> receivedSignatures = java.util.Collections.synchronizedList(new java.util.ArrayList<>());
    private volatile boolean failMode = false;
    private final ConcurrentHashMap<String, String> headers = new ConcurrentHashMap<>();

    @AfterEach
    void stopServer() {
        if (server != null) {
            server.stop(0);
        }
    }

    /** 起本地接收端：校验签名并记录请求；failMode 时返回 500 */
    private int startReceiver(boolean fail) throws Exception {
        this.failMode = fail;
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/hook", exchange -> {
            hits.incrementAndGet();
            byte[] body = exchange.getRequestBody().readAllBytes();
            String text = new String(body, StandardCharsets.UTF_8);
            receivedBodies.add(text);
            receivedSignatures.add(exchange.getRequestHeaders().getFirst(JiraConstants.WEBHOOK_SIGNATURE_HEADER));
            headers.put("event", exchange.getRequestHeaders().getFirst(JiraConstants.WEBHOOK_EVENT_HEADER));
            int code = failMode ? 500 : 200;
            exchange.sendResponseHeaders(code, -1);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write((failMode ? "boom" : "ok").getBytes(StandardCharsets.UTF_8));
            }
        });
        server.start();
        return server.getAddress().getPort();
    }

    private JiraWebhookService webhookService() {
        return new JiraWebhookService(
                session.getMapper(com.aip.platform.jira.mapper.JiraWebhookMapper.class),
                session.getMapper(com.aip.platform.jira.mapper.JiraWebhookLogMapper.class),
                Mockito.mock(com.aip.platform.jira.service.IJiraProjectService.class),
                new com.fasterxml.jackson.databind.ObjectMapper(),
                Runnable::run);
    }

    private static JiraIssue issue() {
        JiraIssue issue = new JiraIssue();
        issue.setIssueId(102L);
        issue.setIssueNo("NRM-2");
        issue.setProjectId(1L);
        issue.setTitle("标签边界用例");
        return issue;
    }

    // ==================== 签名 ====================

    @Test
    void hmacSha256SignatureIsVerifiableByReceiver() throws Exception {
        String secret = "s3cr3t";
        String body = "{\"event\":\"TRANSITIONED\",\"issueNo\":\"NRM-2\"}";
        String signature = JiraWebhookService.sign(secret, body);
        // 接收方同算法校验
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        String expected = HexFormat.of().formatHex(mac.doFinal(body.getBytes(StandardCharsets.UTF_8)));
        assertEquals(expected, signature);
        assertNotEquals(signature, JiraWebhookService.sign("other", body));
        assertNotEquals(signature, JiraWebhookService.sign(secret, body + " "));
    }

    @Test
    void deliveryCarriesVerifiableSignatureHeader() throws Exception {
        int port = startReceiver(false);
        exec("INSERT INTO jira_webhook (webhook_id, project_id, url, secret, events, enabled, del_flag)"
                + " VALUES (10, 1, 'http://127.0.0.1:" + port + "/hook', 's3cr3t', 'TRANSITIONED', 1, 0)");
        JiraWebhookService service = webhookService();
        service.dispatchIssueEvent(1L, JiraConstants.TRIGGER_TRANSITIONED, issue(), "待办 → 进行中");
        assertEquals(1, hits.get(), "直连执行器应同步完成投递");
        String body = receivedBodies.get(0);
        assertTrue(body.contains("\"event\":\"TRANSITIONED\""));
        assertTrue(body.contains("NRM-2"));
        assertEquals("TRANSITIONED", headers.get("event"));
        // 接收方用密钥校验签名头
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec("s3cr3t".getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        String expected = HexFormat.of().formatHex(mac.doFinal(body.getBytes(StandardCharsets.UTF_8)));
        assertEquals(expected, receivedSignatures.get(0));
        // 投递日志成功
        assertEquals(1L, count("SELECT COUNT(1) FROM jira_webhook_log WHERE webhook_id = 10 AND status = 'SUCCESS'"));
        assertEquals("0", queryValue("SELECT retry_count FROM jira_webhook_log WHERE webhook_id = 10"));
    }

    // ==================== 失败重试 ====================

    @Test
    void failedDeliveryRetriesFixedTimesAndLogsFailure() throws Exception {
        int port = startReceiver(true);
        exec("INSERT INTO jira_webhook (webhook_id, project_id, url, secret, events, enabled, del_flag)"
                + " VALUES (11, 1, 'http://127.0.0.1:" + port + "/hook', 's3cr3t', 'TRANSITIONED', 1, 0)");
        JiraWebhookService service = webhookService();
        service.dispatchIssueEvent(1L, JiraConstants.TRIGGER_TRANSITIONED, issue(), "待办 → 进行中");
        // 固定次数：1 次首发 + 2 次重试 = 3 次尝试
        assertEquals(JiraConstants.WEBHOOK_MAX_ATTEMPTS, hits.get());
        assertEquals(3, receivedSignatures.size());
        // 投递日志标记失败与重试次数
        assertEquals(1L, count("SELECT COUNT(1) FROM jira_webhook_log WHERE webhook_id = 11 AND status = 'FAILED'"));
        assertEquals("2", queryValue("SELECT retry_count FROM jira_webhook_log WHERE webhook_id = 11"));
        String lastError = queryValue("SELECT last_error FROM jira_webhook_log WHERE webhook_id = 11");
        assertNotNull(lastError);
        assertTrue(lastError.contains("500"));
    }

    @Test
    void disabledWebhookNotDelivered() throws Exception {
        int port = startReceiver(false);
        exec("INSERT INTO jira_webhook (webhook_id, project_id, url, secret, events, enabled, del_flag)"
                + " VALUES (12, 1, 'http://127.0.0.1:" + port + "/hook', 's3cr3t', 'TRANSITIONED', 0, 0)");
        JiraWebhookService service = webhookService();
        service.dispatchIssueEvent(1L, JiraConstants.TRIGGER_TRANSITIONED, issue(), "待办 → 进行中");
        assertEquals(0, hits.get());
        assertEquals(0L, count("SELECT COUNT(1) FROM jira_webhook_log"));
    }

    @Test
    void eventSubscriptionFilter() throws Exception {
        int port = startReceiver(false);
        // 只订阅 ASSIGNED；派发 TRANSITIONED 不投
        exec("INSERT INTO jira_webhook (webhook_id, project_id, url, secret, events, enabled, del_flag)"
                + " VALUES (13, 1, 'http://127.0.0.1:" + port + "/hook', 's3cr3t', 'ASSIGNED', 1, 0)");
        JiraWebhookService service = webhookService();
        service.dispatchIssueEvent(1L, JiraConstants.TRIGGER_TRANSITIONED, issue(), "待办 → 进行中");
        assertEquals(0, hits.get());
        service.dispatchIssueEvent(1L, JiraConstants.TRIGGER_ASSIGNED, issue(), "指派给 张伟");
        assertEquals(1, hits.get());
    }
}
