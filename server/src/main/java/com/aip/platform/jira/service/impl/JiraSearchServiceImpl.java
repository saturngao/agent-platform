package com.aip.platform.jira.service.impl;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import com.aip.platform.common.BusinessException;
import com.aip.platform.common.PageResult;
import com.aip.platform.common.SecurityUtils;
import com.aip.platform.jira.entity.JiraField;
import com.aip.platform.jira.entity.JiraIssue;
import com.aip.platform.jira.entity.JiraLabel;
import com.aip.platform.jira.jql.JqlAst;
import com.aip.platform.jira.jql.JqlCondition;
import com.aip.platform.jira.jql.JqlParser;
import com.aip.platform.jira.jql.JqlSchema;
import com.aip.platform.jira.jql.JqlTranslator;
import com.aip.platform.jira.mapper.JiraFieldMapper;
import com.aip.platform.jira.mapper.JiraIssueMapper;
import com.aip.platform.jira.mapper.JiraLabelMapper;
import com.aip.platform.jira.service.IJiraSearchService;
import com.aip.platform.system.vo.PageParam;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * JIRA JQL 搜索与快速搜索实现
 *
 * <p>链路：{@code JqlParser}（语法）→ {@code JqlSchema}（白名单）→
 * {@code JqlTranslator}（参数化条件片段）→ Mapper 执行（三参数数据权限 + 分页）。
 * 用户输入永不进入 SQL 文本（design D6）。</p>
 */
@Service
@RequiredArgsConstructor
public class JiraSearchServiceImpl implements IJiraSearchService {

    private final JiraIssueMapper issueMapper;
    private final JiraFieldMapper fieldMapper;
    private final JiraLabelMapper labelMapper;

    @Override
    public PageResult<JiraIssue> search(PageParam query, String jql) {
        JqlCondition condition = translate(jql);
        return execute(query, condition.getWhereSql(), condition.getParams(),
                condition.getOrderBySql());
    }

    @Override
    public PageResult<JiraIssue> quickSearch(PageParam query, String keyword) {
        String kw = keyword == null ? "" : keyword.trim();
        if (kw.isEmpty()) {
            throw new BusinessException("快速搜索关键字不能为空");
        }
        boolean admin = SecurityUtils.isSuperAdmin();
        Long userId = SecurityUtils.getUserId();
        if (PageParam.isNoPaging(query)) {
            List<JiraIssue> rows = issueMapper.selectQuickList(kw, admin, userId);
            fillLabelNames(rows);
            return PageResult.page(rows, 1, Math.max(rows.size(), 1));
        }
        IPage<JiraIssue> page = new Page<>(query.getPageNum(), query.getPageSize());
        IPage<JiraIssue> result = issueMapper.selectQuickPage(page, kw, admin, userId);
        fillLabelNames(result.getRecords());
        return PageResult.of(result.getRecords(), result.getTotal(), result.getCurrent(), result.getSize());
    }

    @Override
    public void validateJql(String jql) {
        translate(jql);
    }

    // ==================== 私有辅助 ====================

    /** 解析 + 白名单翻译（语法错误/未知字段抛 400） */
    private JqlCondition translate(String jql) {
        JqlAst.JqlQuery ast = JqlParser.parse(jql);
        JqlSchema schema = new JqlSchema(fieldMapper.selectList(
                new LambdaQueryWrapper<JiraField>().eq(JiraField::getEnabled, 1)));
        return new JqlTranslator(schema).translate(ast);
    }

    /** 分页/全量执行（page<=0 或 size<=0 全量），数据权限三参数内联 */
    private PageResult<JiraIssue> execute(PageParam query, String jqlSql,
                                          List<Object> params, String orderBySql) {
        boolean admin = SecurityUtils.isSuperAdmin();
        Long userId = SecurityUtils.getUserId();
        if (PageParam.isNoPaging(query)) {
            List<JiraIssue> rows = issueMapper.selectJqlList(jqlSql, params, orderBySql, admin, userId);
            fillLabelNames(rows);
            return PageResult.page(rows, 1, Math.max(rows.size(), 1));
        }
        IPage<JiraIssue> page = new Page<>(query.getPageNum(), query.getPageSize());
        IPage<JiraIssue> result = issueMapper.selectJqlPage(page, jqlSql, params, orderBySql,
                admin, userId);
        fillLabelNames(result.getRecords());
        return PageResult.of(result.getRecords(), result.getTotal(), result.getCurrent(), result.getSize());
    }

    /** 批量回填标签名（label_ids 逗号分隔 → 名称逗号分隔） */
    private void fillLabelNames(List<JiraIssue> rows) {
        if (CollUtil.isEmpty(rows)) {
            return;
        }
        List<Long> labelIds = new ArrayList<>();
        for (JiraIssue row : rows) {
            collectIds(row.getLabelIds(), labelIds);
        }
        if (labelIds.isEmpty()) {
            return;
        }
        Map<Long, String> nameMap = labelMapper.selectBatchIds(labelIds).stream()
                .collect(Collectors.toMap(JiraLabel::getLabelId, JiraLabel::getName, (a, b) -> a));
        for (JiraIssue row : rows) {
            if (StrUtil.isNotBlank(row.getLabelIds())) {
                String names = java.util.Arrays.stream(row.getLabelIds().split(","))
                        .map(String::trim)
                        .filter(t -> !t.isEmpty())
                        .map(t -> {
                            try {
                                return nameMap.getOrDefault(Long.valueOf(t), t);
                            } catch (NumberFormatException e) {
                                return t;
                            }
                        })
                        .collect(Collectors.joining(","));
                row.setLabelNames(names);
            }
        }
    }

    private static void collectIds(String labelIds, List<Long> out) {
        if (StrUtil.isBlank(labelIds)) {
            return;
        }
        for (String s : labelIds.split(",")) {
            String t = s.trim();
            if (!t.isEmpty()) {
                try {
                    out.add(Long.valueOf(t));
                } catch (NumberFormatException ignored) {
                    // 非法 ID 忽略
                }
            }
        }
    }
}
