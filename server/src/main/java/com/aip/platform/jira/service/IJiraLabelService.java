package com.aip.platform.jira.service;

import com.aip.platform.jira.entity.JiraLabel;

import java.util.List;

/**
 * JIRA 标签维护入口（验收缺口 G2：项目内维护，名称唯一）
 */
public interface IJiraLabelService {

    /** 项目内标签列表 */
    List<JiraLabel> selectLabels(Long projectId);

    /** 创建标签（项目内名称唯一） */
    JiraLabel insertLabel(JiraLabel label);

    /** 编辑标签（名称/颜色） */
    int updateLabel(JiraLabel label);

    /** 批量删除标签（从所有 Issue 的 label_ids 移除后逻辑删除，Issue 本身不受影响） */
    int deleteLabels(List<Long> ids);
}
