package com.aip.platform.jira.service;

import com.aip.platform.jira.entity.JiraEpic;

import java.util.List;

/**
 * JIRA Epic 维护入口（验收缺口 G4：创建/编辑/删除）
 */
public interface IJiraEpicService {

    /** 项目内 Epic 列表（含未挂 Issue 的） */
    List<JiraEpic> selectEpics(Long projectId);

    /** 创建 Epic（项目内名称唯一） */
    JiraEpic insertEpic(JiraEpic epic);

    /** 编辑 Epic（名称/颜色/状态/完成度） */
    int updateEpic(JiraEpic epic);

    /** 批量删除 Epic（引用其的 Issue 置空 epic_id 后逻辑删除） */
    int deleteEpics(List<Long> ids);
}
