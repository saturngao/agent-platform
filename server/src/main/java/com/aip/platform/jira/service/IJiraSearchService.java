package com.aip.platform.jira.service;

import com.aip.platform.common.PageResult;
import com.aip.platform.jira.entity.JiraIssue;
import com.aip.platform.system.vo.PageParam;

/**
 * JIRA JQL 搜索与快速搜索服务
 */
public interface IJiraSearchService {

    /**
     * JQL 搜索（语法校验 → 白名单翻译 → 参数化执行 → 数据权限过滤 → 分页）
     */
    PageResult<JiraIssue> search(PageParam query, String jql);

    /**
     * 快速搜索：编号精确 > 标题模糊 > 标签相关度
     */
    PageResult<JiraIssue> quickSearch(PageParam query, String keyword);

    /**
     * 仅校验并翻译 JQL（筛选器保存前调用）；非法语法/未知字段抛 400 业务异常
     */
    void validateJql(String jql);
}
