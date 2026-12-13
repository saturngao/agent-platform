package com.aip.platform.jira.controller;

import com.aip.platform.common.PageResult;
import com.aip.platform.common.R;
import com.aip.platform.jira.JiraConstants;
import com.aip.platform.jira.automation.JiraChangeHistoryService;
import com.aip.platform.jira.entity.JiraChangeHistory;
import com.aip.platform.jira.entity.JiraIssue;
import com.aip.platform.jira.service.IJiraIssueLinkService;
import com.aip.platform.jira.service.IJiraIssueService;
import com.aip.platform.jira.service.IJiraIssueTransferService;
import com.aip.platform.jira.vo.JiraIssueLinkVO;
import com.aip.platform.system.vo.PageParam;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

/**
 * JIRA Issue 接口
 *
 * <p>REST 双映射兼容前端：{@code ""} 与 {@code /list}、{@code /add}、{@code /edit}、{@code /remove/{ids}} 均可访问。</p>
 */
@RestController
@RequestMapping("/api/jira/issue")
@RequiredArgsConstructor
public class JiraIssueController {

    private final IJiraIssueService issueService;
    private final JiraChangeHistoryService historyService;
    private final com.aip.platform.jira.work.JiraWorkBridgeService workBridge;
    private final IJiraIssueTransferService transferService;
    private final IJiraIssueLinkService issueLinkService;

    /**
     * Issue 列表（分页）
     */
    @GetMapping({"", "/list"})
    public R<PageResult<JiraIssue>> list(JiraIssue issue, PageParam query) {
        return R.ok(issueService.selectPage(query, issue));
    }

    /**
     * Issue 详情（含子任务）
     */
    @GetMapping({"/{issueId}", "/detail/{issueId}"})
    public R<JiraIssue> detail(@PathVariable("issueId") Long issueId) {
        return R.ok(issueService.selectById(issueId));
    }

    /**
     * 新增 Issue
     */
    @PreAuthorize("@permissionChecker.has('jira:issue:add')")
    @PostMapping({"", "/add"})
    public R<JiraIssue> add(@RequestBody JiraIssue issue) {
        issueService.insertIssue(issue);
        return R.ok("新增成功", issue);
    }

    /**
     * 修改 Issue
     */
    @PreAuthorize("@permissionChecker.has('jira:issue:edit')")
    @PutMapping({"", "/edit"})
    public R<Void> edit(@RequestBody JiraIssue issue) {
        issueService.updateIssue(issue);
        return R.ok();
    }

    /**
     * 批量删除 Issue（级联子任务，逻辑删除）
     */
    @PreAuthorize("@permissionChecker.has('jira:issue:remove')")
    @DeleteMapping({"/{ids}", "/remove/{ids}"})
    public R<Void> remove(@PathVariable("ids") List<Long> ids) {
        issueService.deleteIssues(ids);
        return R.ok();
    }

    /**
     * Issue 按状态类别统计：{total, TODO, DOING, DONE}
     */
    @GetMapping("/stat")
    public R<Map<String, Object>> stat(@RequestParam(value = "projectId", required = false) Long projectId) {
        return R.ok(issueService.selectStat(projectId));
    }

    /**
     * 创建/编辑弹窗下拉数据：类型、状态、标签、Epic、组件
     */
    @GetMapping("/options")
    public R<Map<String, Object>> options(@RequestParam("projectId") Long projectId) {
        return R.ok(issueService.selectOptions(projectId));
    }

    /**
     * Issue 变更历史（字段级留痕，时间倒序，不可编辑）
     */
    @GetMapping({"/history/{issueId}", "/history"})
    public R<List<JiraChangeHistory>> history(@PathVariable("issueId") Long issueId) {
        return R.ok(historyService.selectByIssue(issueId));
    }

    /**
     * 转迁 Issue（列表/详情页转迁按钮）：弹窗补填必填字段后提交，
     * 走 updateIssue 完整校验链（规则存在→角色→条件→必填字段）。
     */
    @PreAuthorize("@permissionChecker.has('jira:issue:edit')")
    @PutMapping("/transition")
    public R<Void> transition(@RequestBody JiraIssue issue) {
        issue.setChangeSource(JiraConstants.SOURCE_LIST);
        issueService.updateIssue(issue);
        return R.ok("转迁成功");
    }

    /**
     * 批量转迁（20 条仅 1 条聚合通知；任一校验失败整体回滚）
     */
    @PreAuthorize("@permissionChecker.has('jira:issue:edit')")
    @PutMapping("/transition/bulk")
    public R<Integer> transitionBulk(@RequestBody BulkTransitionVO vo) {
        return R.ok(issueService.transitionIssues(vo.getIssueIds(), vo.getToStatusId()));
    }

    /**
     * 批量转迁请求体
     */
    @Data
    public static class BulkTransitionVO {
        private List<Long> issueIds;
        private Long toStatusId;
    }

    /**
     * Issue 关联工作任务（work-integration：单向引用，单关联上限校验）
     */
    @PreAuthorize("@permissionChecker.has('jira:issue:edit')")
    @PostMapping("/work-task")
    public R<Void> linkWorkTask(@RequestBody WorkTaskLinkVO vo) {
        workBridge.linkTask(vo.getIssueId(), vo.getTaskId());
        return R.ok("关联成功");
    }

    // ==================== Issue 间关联（验收缺口 G1） ====================

    /**
     * Issue 详情关联区：双向（我发起的 + 指向我的；「阻塞」在两端详情都可见）
     */
    @GetMapping({"/link/list", "/link"})
    public R<List<JiraIssueLinkVO>> links(@RequestParam("issueId") Long issueId) {
        return R.ok(issueLinkService.selectLinksForIssue(issueId));
    }

    /**
     * 创建 Issue 关联（类型 BLOCKS/DUPLICATES/RELATES；自关联/重复关联被拒绝）
     */
    @PreAuthorize("@permissionChecker.has('jira:issue:edit')")
    @PostMapping("/link")
    public R<Void> addLink(@RequestBody IssueLinkVO vo) {
        issueLinkService.insertLink(vo.getFromIssueId(), vo.getToIssueId(), vo.getLinkType());
        return R.ok("关联成功");
    }

    /**
     * 删除 Issue 关联（逻辑删除）
     */
    @PreAuthorize("@permissionChecker.has('jira:issue:edit')")
    @DeleteMapping("/link/{linkId}")
    public R<Void> removeLink(@PathVariable("linkId") Long linkId) {
        issueLinkService.deleteLink(linkId);
        return R.ok("已解除关联");
    }

    /**
     * Issue 间关联请求体
     */
    @Data
    public static class IssueLinkVO {
        private Long fromIssueId;
        private Long toIssueId;
        /** BLOCKS / DUPLICATES / RELATES */
        private String linkType;
    }

    /**
     * Issue 解除工作任务关联（置空引用，不动 work_task 本身）
     */
    @PreAuthorize("@permissionChecker.has('jira:issue:edit')")
    @DeleteMapping("/work-task/{issueId}")
    public R<Void> unlinkWorkTask(@PathVariable("issueId") Long issueId) {
        workBridge.unlinkTask(issueId);
        return R.ok("已解除关联");
    }

    /**
     * 关联工作任务请求体
     */
    @Data
    public static class WorkTaskLinkVO {
        private Long issueId;
        private Long taskId;
    }

    // ==================== 导入导出（任务组 10，spec reporting） ====================

    /**
     * 导出当前查询结果为 CSV：与列表页筛选 / JQL 搜索同一查询链路；
     * UTF-8 with BOM（Excel 中文不乱码）+ RFC4180 转义；需 jira:issue:export 权限
     */
    @PreAuthorize("@permissionChecker.has('jira:issue:export')")
    @GetMapping("/export")
    public ResponseEntity<byte[]> export(JiraIssue issue,
                                         @RequestParam(value = "jql", required = false) String jql) {
        byte[] csv = transferService.exportCsv(issue, jql);
        String fileName = URLEncoder.encode("jira-issues.csv", StandardCharsets.UTF_8)
                .replace("+", "%20");
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename*=UTF-8''" + fileName)
                .contentType(MediaType.parseMediaType("text/csv;charset=UTF-8"))
                .body(csv);
    }

    /**
     * 导入模板下载（列头 + 示例行，UTF-8 with BOM）；需 jira:issue:import 权限
     */
    @PreAuthorize("@permissionChecker.has('jira:issue:import')")
    @GetMapping("/import/template")
    public ResponseEntity<byte[]> importTemplate() {
        String fileName = URLEncoder.encode("jira-issue-import-template.csv", StandardCharsets.UTF_8)
                .replace("+", "%20");
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename*=UTF-8''" + fileName)
                .contentType(MediaType.parseMediaType("text/csv;charset=UTF-8"))
                .body(transferService.importTemplate());
    }

    /**
     * CSV 批量导入创建 Issue：逐行校验（错误带行号与列名）、任一行失败整批回滚、
     * 单次上限 1000 行；需 jira:issue:import 权限
     */
    @PreAuthorize("@permissionChecker.has('jira:issue:import')")
    @PostMapping("/import")
    public R<Map<String, Object>> importIssues(@RequestParam("projectId") Long projectId,
                                               @RequestParam("file") MultipartFile file) {
        return R.ok("导入成功", transferService.importCsv(projectId, file));
    }
}
