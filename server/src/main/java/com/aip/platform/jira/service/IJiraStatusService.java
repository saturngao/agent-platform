package com.aip.platform.jira.service;

import com.aip.platform.jira.entity.JiraStatus;

import java.util.List;

/**
 * JIRA 状态维护入口（验收缺口 G6：新增/编辑/排序，类别 TODO/DOING/DONE）
 */
public interface IJiraStatusService {

    /** 项目内状态列表（按 sort） */
    List<JiraStatus> selectStatuses(Long projectId);

    /** 新增状态（项目内名称唯一；类别校验） */
    JiraStatus insertStatus(JiraStatus status);

    /** 编辑状态（名称/类别/排序） */
    int updateStatus(JiraStatus status);

    /** 批量删除状态（被 Issue/转迁规则/看板列引用时拒绝并提示数量） */
    int deleteStatuses(List<Long> ids);
}
