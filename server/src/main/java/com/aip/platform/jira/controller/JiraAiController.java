package com.aip.platform.jira.controller;

import com.aip.platform.common.R;
import com.aip.platform.jira.ai.JiraAiService;
import com.aip.platform.jira.entity.JiraSprint;
import com.aip.platform.jira.vo.JiraAiDuplicateItemVO;
import com.aip.platform.jira.vo.JiraAiDuplicateVO;
import com.aip.platform.jira.vo.JiraAiSuggestResultVO;
import com.aip.platform.jira.vo.JiraAiSuggestVO;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * JIRA AI 辅助接口（任务组 11）
 *
 * <p>全部入口需 {@code jira:ai:run} 按钮；查询类数据可见性在服务内按项目数据权限校验。
 * AI 输出仅作参考返回（除 Sprint 总结按用户触发落库），不自动修改 Issue 字段、
 * 状态或权限数据（spec AI 结果安全边界）；无可用模型时返回友好业务错误。</p>
 */
@RestController
@RequestMapping("/api/jira/ai")
@RequiredArgsConstructor
public class JiraAiController {

    private final JiraAiService aiService;

    /**
     * 类型与优先级建议（创建/编辑表单「AI 建议」入口；结果不自动写入表单）
     */
    @PreAuthorize("@permissionChecker.has('jira:ai:run')")
    @PostMapping("/suggest")
    public R<JiraAiSuggestResultVO> suggest(@RequestBody JiraAiSuggestVO body) {
        return R.ok(aiService.suggestTypeAndPriority(body));
    }

    /**
     * 疑似重复检测（创建表单/详情页「查重」入口；返回 Top N，不阻塞保存）
     */
    @PreAuthorize("@permissionChecker.has('jira:ai:run')")
    @PostMapping("/duplicate")
    public R<List<JiraAiDuplicateItemVO>> duplicate(@RequestBody JiraAiDuplicateVO body) {
        return R.ok(aiService.detectDuplicates(body));
    }

    /**
     * Sprint 总结（已关闭 Sprint；生成后保存 summary_md，可重新生成覆盖）
     */
    @PreAuthorize("@permissionChecker.has('jira:ai:run')")
    @PostMapping("/sprint-summary/{sprintId}")
    public R<JiraSprint> sprintSummary(@PathVariable("sprintId") Long sprintId) {
        return R.ok("总结已生成", aiService.generateSprintSummary(sprintId));
    }

    /**
     * 发布说明润色（仅返回润色文本，前端替换编辑器内容由用户确认保存）
     */
    @PreAuthorize("@permissionChecker.has('jira:ai:run')")
    @PostMapping("/notes-polish/{versionId}")
    public R<String> notesPolish(@PathVariable("versionId") Long versionId) {
        return R.ok(aiService.polishReleaseNotes(versionId));
    }

    /**
     * 评论摘要（评论超过 20 条时；即时生成不落库）
     */
    @PreAuthorize("@permissionChecker.has('jira:ai:run')")
    @PostMapping("/comment-summary/{issueId}")
    public R<String> commentSummary(@PathVariable("issueId") Long issueId) {
        return R.ok(aiService.summarizeComments(issueId));
    }
}
