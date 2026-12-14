package com.aip.platform.jira.service;

import com.aip.platform.jira.entity.JiraIssueLink;
import com.aip.platform.jira.vo.JiraIssueLinkVO;

import java.util.List;

/**
 * JIRA Issue 关联维护入口（验收缺口 G1：阻塞/重复/关联，双向展示）
 */
public interface IJiraIssueLinkService {

    /** Issue 详情的关联区：双向（发起 + 被指向），对端不可见时过滤 */
    List<JiraIssueLinkVO> selectLinksForIssue(Long issueId);

    /** 创建关联（类型/自关联/同项目/重复校验，双方留痕） */
    JiraIssueLink insertLink(Long fromIssueId, Long toIssueId, String linkType);

    /** 删除关联（逻辑删除，双方留痕） */
    int deleteLink(Long linkId);

    /** Issue 被逻辑删除时级联删除其全部关联（deleteIssues 调用） */
    void deleteLinksByIssue(Long issueId);
}
