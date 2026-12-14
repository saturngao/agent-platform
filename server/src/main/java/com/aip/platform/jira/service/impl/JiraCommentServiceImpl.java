package com.aip.platform.jira.service.impl;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import com.aip.platform.common.BusinessException;
import com.aip.platform.common.SecurityUtils;
import com.aip.platform.jira.JiraConstants;
import com.aip.platform.jira.automation.JiraAutomationService;
import com.aip.platform.jira.automation.JiraWebhookService;
import com.aip.platform.jira.entity.JiraComment;
import com.aip.platform.jira.entity.JiraIssue;
import com.aip.platform.jira.mapper.JiraCommentMapper;
import com.aip.platform.jira.mapper.JiraIssueMapper;
import com.aip.platform.jira.notify.JiraNotifyService;
import com.aip.platform.jira.service.IJiraCommentService;
import com.aip.platform.jira.util.JiraMentions;
import com.aip.platform.system.entity.User;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * JIRA Issue 评论实现
 *
 * <p>Markdown 由前端渲染（html:false 禁脚本），后端存原文；
 * @提及在保存时解析为平台用户（用户名优先、昵称兜底），不存在的用户原文保留且不产生通知。</p>
 */
@Service
@RequiredArgsConstructor
public class JiraCommentServiceImpl implements IJiraCommentService {

    private final JiraCommentMapper commentMapper;
    private final JiraIssueMapper issueMapper;
    private final JiraNotifyService notifyService;
    private final JiraAutomationService automationService;
    private final JiraWebhookService webhookService;

    @Override
    public List<JiraComment> selectByIssue(Long issueId) {
        requireVisibleIssue(issueId);
        List<JiraComment> comments = commentMapper.selectByIssue(issueId);
        fillMentionNames(comments);
        return comments;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public JiraComment addComment(Long issueId, String content) {
        if (issueId == null) {
            throw new BusinessException("Issue ID 不能为空");
        }
        if (StrUtil.isBlank(content)) {
            throw new BusinessException("评论内容不能为空");
        }
        JiraIssue issue = requireVisibleIssue(issueId);

        JiraComment comment = new JiraComment();
        comment.setIssueId(issueId);
        comment.setContent(content);
        comment.setEditedFlag(0);
        // @提及解析：用户名优先，昵称兜底；不存在的用户原文保留
        List<Long> mentionedIds = resolveMentions(content);
        comment.setMentions(mentionedIds.isEmpty() ? null : joinIds(mentionedIds));
        commentMapper.insert(comment);

        // 通知联动（排除操作人自己在 notify 服务内完成）
        String summary = summarize(content);
        notifyService.notifyMentioned(issue, mentionedIds, summary);
        notifyService.notifyCommented(issue, summary, mentionedIds);

        // 自动化 COMMENTED 触发 + webhook 评论事件推送（失败不影响评论本身）
        try {
            automationService.fireCommented(issue);
            webhookService.dispatchIssueEvent(issue.getProjectId(),
                    JiraConstants.TRIGGER_COMMENTED, issue, summary);
        } catch (Exception e) {
            // 触发失败不影响评论
        }

        comment.setAuthorName(currentDisplayName());
        comment.setMentionNames(displayNames(mentionedIds));
        return comment;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int editComment(Long commentId, String content) {
        if (StrUtil.isBlank(content)) {
            throw new BusinessException("评论内容不能为空");
        }
        JiraComment comment = requireOwnComment(commentId, "编辑");
        JiraComment update = new JiraComment();
        update.setCommentId(commentId);
        update.setContent(content);
        update.setEditedFlag(1);
        return commentMapper.updateById(update);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int removeComment(Long commentId) {
        JiraComment comment = requireOwnComment(commentId, "删除");
        return commentMapper.deleteById(comment.getCommentId());
    }

    // ==================== 私有辅助 ====================

    /** Issue 可见性（三参数数据权限；不可见视同不存在） */
    private JiraIssue requireVisibleIssue(Long issueId) {
        JiraIssue q = new JiraIssue();
        q.setIssueId(issueId);
        List<JiraIssue> rows = issueMapper.selectIssueList(q,
                SecurityUtils.isSuperAdmin(), SecurityUtils.getUserId());
        if (rows.isEmpty()) {
            throw new BusinessException("Issue 不存在或已被删除");
        }
        return rows.get(0);
    }

    /** 加载评论并校验操作权（作者本人或超管） */
    private JiraComment requireOwnComment(Long commentId, String action) {
        if (commentId == null) {
            throw new BusinessException("评论 ID 不能为空");
        }
        JiraComment comment = commentMapper.selectById(commentId);
        if (comment == null) {
            throw new BusinessException("评论不存在或已被删除");
        }
        String username = SecurityUtils.getUsername();
        if (!Objects.equals(comment.getCreateBy(), username) && !SecurityUtils.isSuperAdmin()) {
            throw new BusinessException("只能" + action + "自己的评论");
        }
        return comment;
    }

    /** 解析 @提及：返回存在用户的 ID 列表（保持出现顺序去重） */
    List<Long> resolveMentions(String content) {
        Map<Long, Boolean> ids = new LinkedHashMap<>();
        for (String name : JiraMentions.extractNames(content)) {
            Long userId = resolveUser(name);
            if (userId != null) {
                ids.putIfAbsent(userId, Boolean.TRUE);
            }
        }
        return new ArrayList<>(ids.keySet());
    }

    /** 用户名精确匹配优先，昵称精确匹配兜底（直查 sys_user，不走用户数据权限） */
    private Long resolveUser(String name) {
        Long userId = commentMapper.selectUserIdByUsername(name);
        if (userId != null) {
            return userId;
        }
        return commentMapper.selectUserIdByNickname(name);
    }

    /** 评论摘要（去 Markdown 标记、截断） */
    private static String summarize(String content) {
        String plain = content.replaceAll("[#*`>\\[\\]]", " ").replaceAll("\\s+", " ").trim();
        return plain.length() > 80 ? plain.substring(0, 80) + "…" : plain;
    }

    /** 回填提及用户展示名（前端高亮 @提及用） */
    private void fillMentionNames(List<JiraComment> comments) {
        if (CollUtil.isEmpty(comments)) {
            return;
        }
        for (JiraComment comment : comments) {
            if (StrUtil.isNotBlank(comment.getMentions())) {
                comment.setMentionNames(displayNames(splitIds(comment.getMentions())));
            }
        }
    }

    /** ID 列表 → 展示名逗号串（逐个查 sys_user） */
    private String displayNames(List<Long> userIds) {
        if (CollUtil.isEmpty(userIds)) {
            return null;
        }
        return userIds.stream()
                .map(commentMapper::selectUserById)
                .filter(Objects::nonNull)
                .map(u -> StrUtil.blankToDefault(u.getNickname(), u.getUsername()))
                .collect(Collectors.joining(","));
    }

    /** 当前用户展示名 */
    private String currentDisplayName() {
        User user = commentMapper.selectUserById(SecurityUtils.getUserId());
        if (user != null) {
            return StrUtil.blankToDefault(user.getNickname(), user.getUsername());
        }
        return SecurityUtils.getUsername();
    }

    private static String joinIds(List<Long> ids) {
        return ids.stream().map(String::valueOf).collect(Collectors.joining(","));
    }

    private static List<Long> splitIds(String joined) {
        List<Long> ids = new ArrayList<>();
        if (StrUtil.isBlank(joined)) {
            return ids;
        }
        for (String s : joined.split(",")) {
            String t = s.trim();
            if (!t.isEmpty()) {
                try {
                    ids.add(Long.valueOf(t));
                } catch (NumberFormatException ignored) {
                    // 非法 ID 忽略
                }
            }
        }
        return ids;
    }
}
