package com.aip.platform.jira.service;

import com.aip.platform.jira.entity.JiraComponent;

import java.util.List;

/**
 * JIRA 组件维护入口（验收缺口 G3：项目内维护，含默认经办人）
 */
public interface IJiraComponentService {

    /** 项目内组件列表（含默认经办人姓名） */
    List<JiraComponent> selectComponents(Long projectId);

    /** 创建组件（项目内名称唯一；默认经办人存在性校验） */
    JiraComponent insertComponent(JiraComponent component);

    /** 编辑组件（名称/描述/默认经办人） */
    int updateComponent(JiraComponent component);

    /** 批量删除组件（引用其的 Issue 置空 component_id 后逻辑删除） */
    int deleteComponents(List<Long> ids);
}
