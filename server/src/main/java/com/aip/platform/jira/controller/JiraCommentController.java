package com.aip.platform.jira.controller;

import com.aip.platform.common.R;
import com.aip.platform.jira.entity.JiraComment;
import com.aip.platform.jira.service.IJiraCommentService;
import lombok.RequiredArgsConstructor;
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

import java.util.List;

/**
 * JIRA Issue 评论接口
 *
 * <p>查询登录即可（结果经 Issue 数据权限过滤）；新增/编辑/删除需对应按钮权限，
 * 编辑与删除另限作者本人（超管例外）。Markdown 渲染在前端完成（html:false），
 * 后端仅存原文；@提及在保存时解析并联动通知。</p>
 */
@RestController
@RequestMapping("/api/jira/comment")
@RequiredArgsConstructor
public class JiraCommentController {

    private final IJiraCommentService commentService;

    /**
     * 评论列表（时间正序，含作者名与 @提及名）
     */
    @GetMapping({"", "/list"})
    public R<List<JiraComment>> list(@RequestParam("issueId") Long issueId) {
        return R.ok(commentService.selectByIssue(issueId));
    }

    /**
     * 添加评论（body：issueId、content）
     */
    @PreAuthorize("@permissionChecker.has('jira:comment:add')")
    @PostMapping({"", "/add"})
    public R<JiraComment> add(@RequestBody JiraComment comment) {
        return R.ok("评论成功", commentService.addComment(comment.getIssueId(), comment.getContent()));
    }

    /**
     * 编辑评论（body：commentId、content；仅作者本人，置"已编辑"标记）
     */
    @PreAuthorize("@permissionChecker.has('jira:comment:edit')")
    @PutMapping({"", "/edit"})
    public R<Void> edit(@RequestBody JiraComment comment) {
        commentService.editComment(comment.getCommentId(), comment.getContent());
        return R.ok();
    }

    /**
     * 删除评论（逻辑删除，列表不再展示；仅作者本人或超管）
     */
    @PreAuthorize("@permissionChecker.has('jira:comment:remove')")
    @DeleteMapping({"/{commentId}", "/remove/{commentId}"})
    public R<Void> remove(@PathVariable("commentId") Long commentId) {
        commentService.removeComment(commentId);
        return R.ok();
    }
}
