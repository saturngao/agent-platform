package com.aip.platform.jira.service;

import com.aip.platform.common.PageResult;
import com.aip.platform.jira.entity.JiraFilter;

import java.util.List;

/**
 * JIRA 保存的筛选器服务
 */
public interface IJiraFilterService {

    /**
     * 当前用户可见的筛选器：本人创建的全部 + 全部共享筛选器
     */
    List<JiraFilter> selectVisible();

    /**
     * 保存筛选器（保存前校验 JQL 合法性；shared 0 个人 / 1 共享）
     */
    JiraFilter insertFilter(JiraFilter filter);

    /**
     * 编辑筛选器（仅创建者与超管；JQL 变更时重新校验）
     */
    int updateFilter(JiraFilter filter);

    /**
     * 删除筛选器（仅创建者与超管）
     */
    int deleteFilters(List<Long> ids);
}
