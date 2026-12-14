package com.aip.platform.jira.service;

import com.aip.platform.common.PageQuery;
import com.aip.platform.common.PageResult;
import com.aip.platform.jira.entity.JiraIssue;

import java.util.List;
import java.util.Map;

/**
 * JIRA Issue 服务
 */
public interface IJiraIssueService {

    /** 分页查询 Issue（联查展示名 + 数据权限 + 标签名回填） */
    PageResult<JiraIssue> selectPage(PageQuery query, JiraIssue q);

    /** 不分页查询 Issue（导出等） */
    List<JiraIssue> selectList(JiraIssue q);

    /** Issue 详情（含子任务、标签名） */
    JiraIssue selectById(Long issueId);

    /** 创建 Issue（编号原子生成、默认状态、组件默认经办人兜底） */
    JiraIssue insertIssue(JiraIssue issue);

    /** 更新 Issue（含转迁校验链 / 字段级留痕 / 自动化与 webhook 触发） */
    int updateIssue(JiraIssue issue);

    /** 批量转迁（逐个校验、任一失败整体回滚、聚合一条通知） */
    int transitionIssues(List<Long> issueIds, Long toStatusId);

    /** 批量逻辑删除 Issue（级联子任务） */
    int deleteIssues(List<Long> ids);

    /** 按状态类别统计：{total, TODO, DOING, DONE} */
    Map<String, Object> selectStat(Long projectId);

    /** 创建/编辑弹窗下拉数据：类型、状态、标签、Epic、组件、项目成员 */
    Map<String, Object> selectOptions(Long projectId);
}
