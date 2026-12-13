package com.aip.platform.jira.controller;

import com.aip.platform.common.PageResult;
import com.aip.platform.common.R;
import com.aip.platform.jira.entity.JiraIssue;
import com.aip.platform.jira.service.IJiraSearchService;
import com.aip.platform.system.vo.PageParam;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * JIRA 搜索接口（JQL 执行 + 快速搜索）
 *
 * <p>与 Issue 列表一致：登录即可查询（结果经三参数数据权限过滤），
 * page<=0 或 size<=0 时全量返回（遵循平台 PageParam 约定）。</p>
 */
@RestController
@RequestMapping("/api/jira/search")
@RequiredArgsConstructor
public class JiraSearchController {

    private final IJiraSearchService searchService;

    /**
     * JQL 搜索：project = NRM AND status in (待办, 进行中) ORDER BY priority DESC
     */
    @GetMapping({"", "/list"})
    public R<PageResult<JiraIssue>> list(@RequestParam(value = "jql", required = false) String jql,
                                         PageParam query) {
        return R.ok(searchService.search(query, jql));
    }

    /**
     * 快速搜索：编号精确 > 标题模糊 > 标签相关度
     */
    @GetMapping("/quick")
    public R<PageResult<JiraIssue>> quick(@RequestParam("keyword") String keyword,
                                          PageParam query) {
        return R.ok(searchService.quickSearch(query, keyword));
    }
}
