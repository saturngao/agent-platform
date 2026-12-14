package com.aip.platform.jira.ai;

import com.aip.platform.common.BusinessException;
import com.aip.platform.jira.entity.JiraSprint;
import com.aip.platform.jira.vo.JiraAiDuplicateItemVO;
import com.aip.platform.jira.vo.JiraAiDuplicateVO;
import com.aip.platform.jira.vo.JiraAiSuggestResultVO;
import com.aip.platform.jira.vo.JiraAiSuggestVO;
import com.aip.platform.llm.client.LlmResponse;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * JiraAiService 集成测试（H2 真实 Mapper + LlmClient 记录桩）
 *
 * <p>桩保留真实 {@code getOrLoadModel} 链路（无可用模型 → 与生产一致的友好业务异常），
 * 覆写传输层入口并记录调用与 llm_call_log 写入（业务类型 JIRA）。</p>
 */
class JiraAiServiceTest extends JiraAiH2Base {

    private static final String NO_MODEL_MSG = "尚未配置可用的大模型，请先在【模型中心】创建并启用一个 chat 模型";

    // ==================== 11.1 基座：调用与降级 ====================

    @Test
    void suggest_degradesToFriendlyBusinessError_whenNoModelConfigured() {
        JiraAiService service = aiService();
        // 平台未配置任何可用聊天模型：真实 getOrLoadModel 抛出友好业务异常
        Mockito.when(modelService.selectDefaultModel()).thenReturn(null);

        JiraAiSuggestVO vo = new JiraAiSuggestVO();
        vo.setProjectId(1L);
        vo.setTitle("登录页 500 报错");

        // 业务异常（GlobalExceptionHandler → R.fail 业务提示），非未处理系统异常
        assertThatThrownBy(() -> service.suggestTypeAndPriority(vo))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("尚未配置可用的大模型")
                .hasMessageContaining("模型中心");
    }

    @Test
    void suggest_degradesToFriendlyBusinessError_whenModelCallFails() {
        JiraAiService service = aiService();
        llmClient.nextResponse = LlmResponse.fail("HTTP 401: invalid api key");

        JiraAiSuggestVO vo = new JiraAiSuggestVO();
        vo.setProjectId(1L);
        vo.setTitle("登录页 500 报错");

        assertThatThrownBy(() -> service.suggestTypeAndPriority(vo))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("AI 调用失败")
                .hasMessageContaining("HTTP 401");
    }

    @Test
    void suggest_wrapsTransportExceptionAsBusinessError() {
        JiraAiService service = aiService();
        llmClient.nextException = new RuntimeException("connection refused");

        JiraAiSuggestVO vo = new JiraAiSuggestVO();
        vo.setProjectId(1L);
        vo.setTitle("登录页 500 报错");

        assertThatThrownBy(() -> service.suggestTypeAndPriority(vo))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("AI 调用失败")
                .hasMessageContaining("connection refused");
    }

    // ==================== 11.2 类型与优先级建议 ====================

    @Test
    void suggest_returnsTypePriorityAndReason_andLogsAsJiraBizType() {
        JiraAiService service = aiService();
        // 含 ```json 围栏的返回也应可解析
        llmClient.nextResponse = LlmResponse.ok(
                "```json\n{\"type\":\"缺陷\",\"priority\":\"高\",\"reason\":\"描述的是线上报错\"}\n```");

        JiraAiSuggestVO vo = new JiraAiSuggestVO();
        vo.setProjectId(1L);
        vo.setTitle("登录页 500 报错");
        vo.setDescription("登录页偶发 500");

        JiraAiSuggestResultVO result = service.suggestTypeAndPriority(vo);

        assertThat(result.getTypeName()).isEqualTo("缺陷");
        assertThat(result.getTypeId()).isEqualTo(32L); // 项目内同名启用类型回填
        assertThat(result.getPriorityLabel()).isEqualTo("高");
        assertThat(result.getPriorityValue()).isEqualTo("HIGH");
        assertThat(result.getReason()).contains("报错");
        // 调用断言：走默认模型 + 温度/上限/业务类型 JIRA/单号透传
        assertThat(llmClient.callCount()).isEqualTo(1);
        JiraAiH2Base.RecordingLlmClient.Call call = llmClient.calls.get(0);
        assertThat(call.model.getModelId()).isEqualTo(9L);
        assertThat(call.temperature).isEqualTo(0.3);
        assertThat(call.maxTokens).isEqualTo(2000);
        assertThat(call.bizType).isEqualTo("JIRA");
        assertThat(call.bizId).isEqualTo("issue-suggest");
        // 调用日志断言：llm_call_log 按业务类型 JIRA + 单号写入（成功状态）
        assertThat(llmClient.logs).hasSize(1);
        assertThat(llmClient.logs.get(0).getBizType()).isEqualTo("JIRA");
        assertThat(llmClient.logs.get(0).getBizId()).isEqualTo("issue-suggest");
        assertThat(llmClient.logs.get(0).getModelId()).isEqualTo(9L);
        assertThat(llmClient.logs.get(0).getStatus()).isEqualTo(0);
    }

    @Test
    void suggest_rejectsBlankTitle() {
        JiraAiService service = aiService();
        JiraAiSuggestVO vo = new JiraAiSuggestVO();
        vo.setProjectId(1L);
        vo.setTitle(" ");

        assertThatThrownBy(() -> service.suggestTypeAndPriority(vo))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("标题不能为空");
    }

    @Test
    void suggest_rejectsUnparseableModelOutput() {
        JiraAiService service = aiService();
        llmClient.nextResponse = LlmResponse.ok("抱歉，我不是 JSON");

        JiraAiSuggestVO vo = new JiraAiSuggestVO();
        vo.setProjectId(1L);
        vo.setTitle("登录页 500 报错");

        assertThatThrownBy(() -> service.suggestTypeAndPriority(vo))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("解析失败");
    }

    // ==================== 11.3 疑似重复检测 ====================

    @Test
    void duplicate_returnsExistingIssueNoWithScoreAndReason() {
        seedIssue(1, 11, 32, "登录页 500 报错", "线上偶发 500");
        seedIssue(2, 11, 31, "支持报表导出", "导出 CSV");
        JiraAiService service = aiService();
        llmClient.nextResponse = LlmResponse.ok("{\"duplicates\":[{\"issueNo\":\"NRM-1\",\"score\":0.92,"
                + "\"reason\":\"与既有 Issue 描述同一报错问题\"}]}");

        JiraAiDuplicateVO vo = new JiraAiDuplicateVO();
        vo.setProjectId(1L);
        vo.setTitle("登录页报 500");
        List<JiraAiDuplicateItemVO> result = service.detectDuplicates(vo);

        assertThat(result).hasSize(1);
        assertThat(result.get(0).getIssueId()).isEqualTo(1L);
        assertThat(result.get(0).getIssueNo()).isEqualTo("NRM-1");
        assertThat(result.get(0).getTitle()).isEqualTo("登录页 500 报错");
        assertThat(result.get(0).getScore()).isEqualTo(0.92);
        assertThat(result.get(0).getReason()).contains("同一报错");
        // 候选召回断言：相似标题进入模型输入（不相似的不进入）；日志业务类型 JIRA
        assertThat(llmClient.callCount()).isEqualTo(1);
        assertThat(llmClient.lastUserPrompt()).contains("NRM-1").doesNotContain("NRM-2");
        assertThat(llmClient.calls.get(0).bizId).isEqualTo("issue-duplicate");
        assertThat(llmClient.logs.get(0).getBizType()).isEqualTo("JIRA");
    }

    @Test
    void duplicate_skipsModel_whenNoSimilarCandidates() {
        seedIssue(1, 11, 31, "支持报表导出", null);
        JiraAiService service = aiService();

        JiraAiDuplicateVO vo = new JiraAiDuplicateVO();
        vo.setProjectId(1L);
        vo.setTitle("登录页 500 报错");
        List<JiraAiDuplicateItemVO> result = service.detectDuplicates(vo);

        assertThat(result).isEmpty();
        assertThat(llmClient.callCount()).isZero();
    }

    @Test
    void duplicate_dropsModelHallucinatedIssueNo() {
        seedIssue(1, 11, 32, "登录页 500 报错", null);
        JiraAiService service = aiService();
        llmClient.nextResponse = LlmResponse.ok("{\"duplicates\":["
                + "{\"issueNo\":\"NRM-99\",\"score\":0.99,\"reason\":\"幻觉\"},"
                + "{\"issueNo\":\"NRM-1\",\"score\":0.8,\"reason\":\"疑似重复\"}]}");

        JiraAiDuplicateVO vo = new JiraAiDuplicateVO();
        vo.setProjectId(1L);
        vo.setTitle("登录页报 500");
        List<JiraAiDuplicateItemVO> result = service.detectDuplicates(vo);

        assertThat(result).extracting(JiraAiDuplicateItemVO::getIssueNo).containsExactly("NRM-1");
    }

    // ==================== 11.4 Sprint 总结 ====================

    @Test
    void sprintSummary_savesMarkdownAndCanRegenerate() {
        seedSprintForSummary();
        JiraAiService service = aiService();
        llmClient.nextResponse = LlmResponse.ok("# Sprint 回顾：迭代一\n\n## 完成情况\n完成 1 个。\n");
        JiraSprint sprint = service.generateSprintSummary(100L);

        assertThat(sprint.getSummaryMd()).startsWith("# Sprint 回顾");
        assertThat(queryValue("SELECT summary_md FROM jira_sprint WHERE sprint_id = 100"))
                .startsWith("# Sprint 回顾");
        // 聚合事实进入模型输入：完成/遗留/转迁热点/工时
        assertThat(llmClient.callCount()).isEqualTo(1);
        assertThat(llmClient.lastUserPrompt())
                .contains("NRM-1").contains("NRM-2").contains("待办 → 进行中").contains("5.5");
        assertThat(llmClient.calls.get(0).bizId).isEqualTo("sprint-100");
        assertThat(llmClient.logs.get(0).getBizType()).isEqualTo("JIRA");

        // 重新生成覆盖
        llmClient.nextResponse = LlmResponse.ok("# Sprint 回顾：迭代一（v2）");
        JiraSprint again = service.generateSprintSummary(100L);
        assertThat(again.getSummaryMd()).contains("v2");
        assertThat(queryValue("SELECT summary_md FROM jira_sprint WHERE sprint_id = 100")).contains("v2");
    }

    @Test
    void sprintSummary_rejectsNotClosedSprint() {
        exec("INSERT INTO jira_sprint (sprint_id, project_id, name, status, del_flag) VALUES "
                + "(200, 1, '迭代二', 'ACTIVE', 0)");
        JiraAiService service = aiService();

        assertThatThrownBy(() -> service.generateSprintSummary(200L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("仅已关闭的 Sprint");
    }

    // ==================== 11.4 发布说明润色 ====================

    @Test
    void notesPolish_returnsTextWithoutPersisting() {
        exec("INSERT INTO jira_version (version_id, project_id, name, status, notes_md, del_flag) VALUES "
                + "(300, 1, 'v1.2.0', 'UNRELEASED', '# v1.2.0 发布说明（草稿）', 0)");
        seedIssue(1, 13, 32, "修复登录 500 报错", null);
        exec("UPDATE jira_issue SET fix_version_ids = ',300,' WHERE issue_id = 1");
        JiraAiService service = aiService();
        llmClient.nextResponse = LlmResponse.ok("# v1.2.0\n\n本版本修复了登录稳定性问题。");

        String polished = service.polishReleaseNotes(300L);

        assertThat(polished).startsWith("# v1.2.0").contains("登录稳定性");
        // 仅返回润色文本：不落库（用户显式采纳后由既有保存接口持久化）
        assertThat(queryValue("SELECT notes_md FROM jira_version WHERE version_id = 300"))
                .isEqualTo("# v1.2.0 发布说明（草稿）");
        assertThat(llmClient.callCount()).isEqualTo(1);
        assertThat(llmClient.lastUserPrompt()).contains("NRM-1").contains("草稿");
        assertThat(llmClient.calls.get(0).bizId).isEqualTo("version-300");
    }

    @Test
    void notesPolish_rejectsReleasedVersion() {
        exec("INSERT INTO jira_version (version_id, project_id, name, status, notes_md, del_flag) VALUES "
                + "(301, 1, 'v1.1.0', 'RELEASED', '# v1.1.0', 0)");
        JiraAiService service = aiService();

        assertThatThrownBy(() -> service.polishReleaseNotes(301L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("只读快照");
    }

    // ==================== 11.4 评论摘要 ====================

    @Test
    void commentSummary_rejectsBelowThreshold() {
        seedIssue(1, 11, 32, "支付主流程不可用", null);
        for (int i = 1; i <= 20; i++) {
            exec("INSERT INTO jira_comment (issue_id, content, edited_flag, del_flag, create_by) "
                    + "VALUES (1, '第" + i + "条评论', 0, 0, 'admin')");
        }
        JiraAiService service = aiService();

        assertThatThrownBy(() -> service.summarizeComments(1L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("20");
        assertThat(llmClient.callCount()).isZero();
    }

    @Test
    void commentSummary_returnsMarkdownForLongDiscussion() {
        seedIssue(1, 11, 32, "支付主流程不可用", null);
        for (int i = 1; i <= 35; i++) {
            exec("INSERT INTO jira_comment (issue_id, content, edited_flag, del_flag, create_by) "
                    + "VALUES (1, '第" + i + "条评论：分歧点讨论', 0, 0, 'admin')");
        }
        JiraAiService service = aiService();
        llmClient.nextResponse = LlmResponse.ok("## 结论\n应回滚支付网关配置。\n\n## 待办清单\n- 补充监控");

        String summary = service.summarizeComments(1L);

        assertThat(summary).contains("## 结论").contains("待办");
        // 即时生成不落库：评论表数量不变
        assertThat(count("SELECT COUNT(1) FROM jira_comment WHERE issue_id = 1 AND del_flag = 0"))
                .isEqualTo(35);
        assertThat(llmClient.callCount()).isEqualTo(1);
        assertThat(llmClient.calls.get(0).bizId).isEqualTo("issue-1-comments");
        assertThat(llmClient.lastUserPrompt()).contains("35 条");
    }

    // ==================== 种子辅助 ====================

    /** 关闭 Sprint + 本期成员（1 完成、1 遗留移出）+ 状态留痕 + 工时 */
    private void seedSprintForSummary() {
        exec("INSERT INTO jira_sprint (sprint_id, project_id, name, status, closed_at, del_flag) VALUES "
                + "(100, 1, '迭代一', 'CLOSED', '2026-12-01 18:00:00', 0)");
        seedIssue(1, 13, 31, "登录页改造", null);   // 完成，仍在 Sprint
        seedIssue(2, 11, 32, "遗留的支付缺陷", null); // 遗留，关闭时移回 Backlog
        exec("UPDATE jira_issue SET sprint_id = 100, sprint_rank = 1 WHERE issue_id = 1");
        exec("INSERT INTO jira_change_history (issue_id, field_name, old_value, new_value, operator, source, del_flag, create_time) VALUES "
                + "(1, '状态', '待办', '进行中', 'admin', 'LIST', 0, '2026-11-20 10:00:00'),"
                + "(1, '状态', '进行中', '完成', 'admin', 'LIST', 0, '2026-11-25 10:00:00'),"
                + "(2, 'Sprint', '迭代一', 'Backlog', 'admin', 'LIST', 0, '2026-12-01 18:00:00')");
        exec("INSERT INTO jira_worklog (issue_id, work_date, hours_spent, del_flag, create_by) VALUES "
                + "(1, '2026-11-21', 3.5, 0, 'admin'), (2, '2026-11-22', 2.0, 0, 'admin')");
    }
}
