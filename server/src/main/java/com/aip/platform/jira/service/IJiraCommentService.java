package com.aip.platform.jira.service;

import com.aip.platform.jira.entity.JiraComment;

import java.util.List;

/**
 * JIRA Issue 评论服务
 */
public interface IJiraCommentService {

    /** 某 Issue 的评论列表（时间正序，逻辑删除不展示，含作者名与提及名） */
    List<JiraComment> selectByIssue(Long issueId);

    /**
     * 添加评论：解析 @提及（用户名优先、昵称兜底）存 mentions 列，
     * 并联动通知（MENTIONED 给被提及者 / COMMENTED 给关注者与直接相关人）
     */
    JiraComment addComment(Long issueId, String content);

    /** 编辑评论（仅作者本人或超管，置 edited_flag=1） */
    int editComment(Long commentId, String content);

    /** 逻辑删除评论（仅作者本人或超管，列表不再展示） */
    int removeComment(Long commentId);
}
