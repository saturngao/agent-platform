package com.aip.platform.jira.service;

import com.aip.platform.jira.entity.JiraIssueType;

import java.util.List;

/**
 * JIRA Issue 类型维护入口（验收缺口 G5：新增/编辑/停用，含被引用保护）
 */
public interface IJiraIssueTypeService {

    /** 项目内类型列表（含已停用，按 sort） */
    List<JiraIssueType> selectTypes(Long projectId);

    /** 新增类型（项目内名称唯一） */
    JiraIssueType insertType(JiraIssueType type);

    /** 编辑类型（名称/图标/颜色/子任务/启用/排序；停用不影响既有 Issue） */
    int updateType(JiraIssueType type);

    /** 批量删除类型（被 Issue 或字段绑定引用时拒绝并提示数量） */
    int deleteTypes(List<Long> ids);
}
