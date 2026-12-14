package com.aip.platform.jira.service.impl;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import com.aip.platform.common.BusinessException;
import com.aip.platform.common.PageResult;
import com.aip.platform.common.SecurityUtils;
import com.aip.platform.jira.JiraConstants;
import com.aip.platform.jira.entity.JiraIssue;
import com.aip.platform.jira.entity.JiraIssueType;
import com.aip.platform.jira.entity.JiraLabel;
import com.aip.platform.jira.entity.JiraProject;
import com.aip.platform.jira.entity.JiraSprint;
import com.aip.platform.jira.entity.JiraVersion;
import com.aip.platform.jira.mapper.JiraIssueMapper;
import com.aip.platform.jira.mapper.JiraIssueTypeMapper;
import com.aip.platform.jira.mapper.JiraLabelMapper;
import com.aip.platform.jira.mapper.JiraSprintMapper;
import com.aip.platform.jira.mapper.JiraVersionMapper;
import com.aip.platform.jira.service.IJiraIssueService;
import com.aip.platform.jira.service.IJiraIssueTransferService;
import com.aip.platform.jira.service.IJiraProjectService;
import com.aip.platform.jira.service.IJiraSearchService;
import com.aip.platform.jira.util.JiraCsv;
import com.aip.platform.jira.util.JiraValidators;
import com.aip.platform.knowledge.parser.CsvParser;
import com.aip.platform.system.entity.User;
import com.aip.platform.system.service.ISysUserService;
import com.aip.platform.system.vo.PageParam;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * JIRA Issue 导入导出实现（任务组 10，spec reporting）
 *
 * <p>导出与列表/JQL 搜索共用同一查询链路（数据权限三参数一致）；
 * 导入逐行校验（必填/枚举/长度/存在性），任一行失败整批拒绝（@Transactional 回滚）。</p>
 */
@Service
@RequiredArgsConstructor
public class JiraIssueTransferServiceImpl implements IJiraIssueTransferService {

    /** 导入列头（与模板一致，顺序固定） */
    static final List<String> IMPORT_HEADERS = List.of("标题", "类型", "优先级", "经办人", "预估工时", "截止日期", "描述");

    /** 模板示例行（导入时自动跳过与它完全一致的数据行） */
    static final List<String> TEMPLATE_EXAMPLE = List.of(
            "示例：修复登录页偶发 500 错误（此行请删除或修改）", "缺陷", "HIGH", "zhangwei", "8", "2030-12-31", "复现步骤见内部文档");

    private static final DateTimeFormatter DATETIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private static final Set<String> PRIORITIES = Set.of(
            "HIGHEST", "HIGH", "MEDIUM", "LOW", "LOWEST");

    /** 上传文件字节数上限（防异常大文件：1000 行常规 CSV 远小于此值） */
    private static final long IMPORT_MAX_BYTES = 10L * 1024 * 1024;

    /** 错误报告最多展示条数（超出汇总提示） */
    private static final int MAX_ERROR_ITEMS = 20;

    private final JiraIssueMapper issueMapper;
    private final JiraIssueTypeMapper typeMapper;
    private final JiraLabelMapper labelMapper;
    private final JiraSprintMapper sprintMapper;
    private final JiraVersionMapper versionMapper;
    private final ISysUserService userService;
    private final IJiraProjectService projectService;
    private final IJiraSearchService searchService;
    private final IJiraIssueService issueService;

    // ==================== 导出 ====================

    @Override
    public byte[] exportCsv(JiraIssue query, String jql) {
        List<JiraIssue> rows;
        if (StrUtil.isNotBlank(jql)) {
            // JQL：与 /api/jira/search 同一查询链路（不分页全量），数据权限内联
            PageParam noPaging = new PageParam();
            noPaging.setPageNum(0L);
            noPaging.setPageSize(0L);
            PageResult<JiraIssue> result = searchService.search(noPaging, jql.trim());
            rows = result.getRows();
        } else {
            // 列表筛选：与 /api/jira/issue 列表同一 Mapper 条件
            JiraIssue condition = query == null ? new JiraIssue() : query;
            if (condition.getPriority() != null) {
                condition.setPriority(condition.getPriority().trim().toUpperCase(Locale.ROOT));
            }
            rows = issueMapper.selectIssueList(condition,
                    SecurityUtils.isSuperAdmin(), SecurityUtils.getUserId());
        }

        // 名称回填：标签 / Sprint / 版本
        fillLabelNames(rows);
        Map<Long, String> sprintNames = nameMap(collectIds(rows.stream()
                .map(JiraIssue::getSprintId).collect(Collectors.toList())), sprintMapper::selectBatchIds);
        Map<Long, String> versionNames = nameMap(collectIds(rows.stream()
                .flatMap(i -> splitIds(i.getFixVersionIds()).stream()).collect(Collectors.toList())),
                versionMapper::selectBatchIds);

        List<String[]> csv = new ArrayList<>();
        csv.add(new String[]{"编号", "项目", "标题", "类型", "状态", "优先级", "经办人",
                "标签", "Sprint", "修复版本", "报告人", "截止日期", "预估工时", "剩余工时", "创建时间"});
        for (JiraIssue issue : rows) {
            csv.add(new String[]{
                    nvl(issue.getIssueNo()),
                    nvl(issue.getProjectName()),
                    nvl(issue.getTitle()),
                    nvl(issue.getTypeName()),
                    nvl(issue.getStatusName()),
                    nvl(issue.getPriority()),
                    nvl(issue.getAssigneeName()),
                    nvl(issue.getLabelNames()),
                    issue.getSprintId() == null ? "" : sprintNames.getOrDefault(issue.getSprintId(), ""),
                    joinVersionNames(issue.getFixVersionIds(), versionNames),
                    nvl(issue.getReporterName()),
                    issue.getDueDate() == null ? "" : issue.getDueDate().toString(),
                    hours(issue.getEstimateHours()),
                    hours(issue.getRemainingHours()),
                    issue.getCreateTime() == null ? "" : DATETIME.format(issue.getCreateTime())
            });
        }
        return JiraCsv.toCsvBytes(csv);
    }

    // ==================== 模板 ====================

    @Override
    public byte[] importTemplate() {
        List<String[]> rows = new ArrayList<>();
        rows.add(IMPORT_HEADERS.toArray(new String[0]));
        rows.add(TEMPLATE_EXAMPLE.toArray(new String[0]));
        return JiraCsv.toCsvBytes(rows);
    }

    // ==================== 导入 ====================

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> importCsv(Long projectId, MultipartFile file) {
        if (projectId == null) {
            throw new BusinessException("目标项目不能为空");
        }
        JiraProject project = projectService.requireProject(projectId);
        if (JiraConstants.PROJECT_ARCHIVED.equals(project.getStatus())) {
            throw new BusinessException("项目已归档，无法导入 Issue");
        }
        projectService.assertIssueWritable(projectId);
        if (file == null || file.isEmpty()) {
            throw new BusinessException("请上传 CSV 文件");
        }
        if (file.getSize() > IMPORT_MAX_BYTES) {
            throw new BusinessException("导入文件过大（上限 10MB）");
        }

        List<String[]> rows = parse(file);
        if (rows.isEmpty()) {
            throw new BusinessException("导入文件为空");
        }
        // 列头校验：必须使用系统模板
        if (rows.get(0).length == 0 || !"标题".equals(StrUtil.trimToEmpty(rows.get(0)[0]))) {
            throw new BusinessException("导入文件格式不正确：请先下载并使用系统提供的导入模板");
        }
        List<String[]> dataRows = rows.subList(1, rows.size());
        dataRows = dataRows.stream()
                .filter(row -> !isTemplateExample(row))
                .collect(Collectors.toList());
        if (dataRows.isEmpty()) {
            throw new BusinessException("导入文件没有数据行（请在模板列头下填写数据）");
        }
        if (dataRows.size() > JiraCsv.IMPORT_MAX_ROWS) {
            throw new BusinessException("单次导入不能超过 " + JiraCsv.IMPORT_MAX_ROWS
                    + " 行，当前 " + dataRows.size() + " 行，请分批导入");
        }

        // 一次性解析校验（错误带行号与列名），全部通过后才进入落库
        List<ParsedRow> parsed = new ArrayList<>();
        List<String> errors = new ArrayList<>();
        ImportContext ctx = buildContext(projectId);
        for (int i = 0; i < dataRows.size(); i++) {
            int rowNo = i + 1;
            String[] row = dataRows.get(i);
            try {
                parsed.add(parseRow(rowNo, row, ctx));
            } catch (BusinessException e) {
                errors.add("第" + rowNo + "行" + e.getMessage());
            }
        }
        if (!errors.isEmpty()) {
            String detail = errors.stream().limit(MAX_ERROR_ITEMS).collect(Collectors.joining("；"));
            if (errors.size() > MAX_ERROR_ITEMS) {
                detail += "；……等共 " + errors.size() + " 处错误";
            }
            throw new BusinessException("导入失败（共 " + errors.size() + " 处错误，已整批回滚）：" + detail);
        }

        // 落库（逐行走与创建 Issue 同一链路：编号/默认值/关注/通知；任一失败由事务整体回滚）
        List<String> issueNos = new ArrayList<>();
        for (ParsedRow row : parsed) {
            JiraIssue issue = new JiraIssue();
            issue.setProjectId(projectId);
            issue.setTitle(row.title);
            issue.setIssueTypeId(row.typeId);
            issue.setPriority(row.priority);
            issue.setAssigneeId(row.assigneeId);
            issue.setEstimateHours(row.estimateHours);
            issue.setDueDate(row.dueDate);
            issue.setDescription(row.description);
            issueService.insertIssue(issue);
            issueNos.add(issue.getIssueNo());
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("imported", issueNos.size());
        result.put("issueNos", issueNos);
        return result;
    }

    // ==================== 导入私有辅助 ====================

    private List<String[]> parse(MultipartFile file) {
        try {
            byte[] bytes = JiraCsv.stripBom(file.getBytes());
            return CsvParser.parseRows(new ByteArrayInputStream(bytes), ',');
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            throw new BusinessException("CSV 文件解析失败：" + e.getMessage());
        }
    }

    /** 项目内可用数据一次性装载（类型名/优先级枚举/用户名） */
    private ImportContext buildContext(Long projectId) {
        ImportContext ctx = new ImportContext();
        ctx.types = typeMapper.selectList(
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<JiraIssueType>()
                        .eq(JiraIssueType::getProjectId, projectId)
                        .eq(JiraIssueType::getEnabled, 1)
                        .orderByAsc(JiraIssueType::getSort));
        ctx.typeByName = ctx.types.stream().collect(Collectors.toMap(
                t -> StrUtil.trimToEmpty(t.getName()), JiraIssueType::getTypeId, (a, b) -> a));
        Map<String, Long> users = new HashMap<>();
        for (User user : userService.selectUserList(new User())) {
            if (StrUtil.isNotBlank(user.getUsername())) {
                users.putIfAbsent(user.getUsername().trim(), user.getUserId());
            }
            if (StrUtil.isNotBlank(user.getNickname())) {
                users.putIfAbsent(user.getNickname().trim(), user.getUserId());
            }
        }
        ctx.userByName = users;
        return ctx;
    }

    private ParsedRow parseRow(int rowNo, String[] row, ImportContext ctx) {
        ParsedRow parsed = new ParsedRow();
        parsed.title = cell(row, 0);
        try {
            JiraValidators.assertTitle(parsed.title);
        } catch (BusinessException e) {
            throw new BusinessException("[标题]：" + e.getMessage());
        }

        // 类型：空 → 项目第一个启用类型；非空 → 必须能解析到项目内启用类型
        String typeName = StrUtil.trimToEmpty(cell(row, 1));
        if (typeName.isEmpty()) {
            if (ctx.types.isEmpty()) {
                throw new BusinessException("[类型]：项目没有可用的 Issue 类型");
            }
            parsed.typeId = ctx.types.get(0).getTypeId();
        } else {
            Long typeId = ctx.typeByName.get(typeName);
            if (typeId == null) {
                throw new BusinessException("[类型]：类型「" + typeName + "」不存在或未启用");
            }
            parsed.typeId = typeId;
        }

        // 优先级：空 → 默认中；非空 → 枚举
        String priority = StrUtil.trimToEmpty(cell(row, 2)).toUpperCase(Locale.ROOT);
        if (priority.isEmpty()) {
            priority = JiraConstants.DEFAULT_PRIORITY;
        } else if (!PRIORITIES.contains(priority)) {
            throw new BusinessException("[优先级]：取值必须是 " + String.join("/", PRIORITIES));
        }
        parsed.priority = priority;

        // 经办人：空 → 不指派；非空 → 按账号或昵称解析
        String assignee = StrUtil.trimToEmpty(cell(row, 3));
        if (!assignee.isEmpty()) {
            Long userId = ctx.userByName.get(assignee);
            if (userId == null) {
                throw new BusinessException("[经办人]：经办人「" + assignee + "」不存在");
            }
            parsed.assigneeId = userId;
        }

        // 预估工时：空 → 不填；非空 → 数值 + 0.5 步进
        String hours = StrUtil.trimToEmpty(cell(row, 4));
        if (!hours.isEmpty()) {
            try {
                parsed.estimateHours = new BigDecimal(hours);
            } catch (NumberFormatException e) {
                throw new BusinessException("[预估工时]：「" + hours + "」不是合法数值");
            }
            try {
                JiraValidators.assertEstimateHours(parsed.estimateHours);
            } catch (BusinessException e) {
                throw new BusinessException("[预估工时]：" + e.getMessage());
            }
        }

        // 截止日期：空 → 不填；非空 → yyyy-MM-dd
        String due = StrUtil.trimToEmpty(cell(row, 5));
        if (!due.isEmpty()) {
            try {
                parsed.dueDate = LocalDate.parse(due);
            } catch (Exception e) {
                throw new BusinessException("[截止日期]：「" + due + "」不是合法日期（应为 yyyy-MM-dd）");
            }
        }

        parsed.description = cell(row, 6);
        return parsed;
    }

    private static String cell(String[] row, int index) {
        if (row == null || index >= row.length) {
            return "";
        }
        String value = row[index];
        return value == null ? "" : value;
    }

    private static boolean isTemplateExample(String[] row) {
        if (row == null || row.length != TEMPLATE_EXAMPLE.size()) {
            return false;
        }
        for (int i = 0; i < TEMPLATE_EXAMPLE.size(); i++) {
            if (!TEMPLATE_EXAMPLE.get(i).equals(StrUtil.trimToEmpty(row[i]))) {
                return false;
            }
        }
        return true;
    }

    // ==================== 导出私有辅助 ====================

    private static String nvl(String value) {
        return StrUtil.blankToDefault(value, "");
    }

    private static String hours(BigDecimal value) {
        return value == null ? "" : value.stripTrailingZeros().toPlainString();
    }

    private static Map<Long, String> nameMap(List<Long> ids,
                                             java.util.function.Function<List<Long>, List<? extends com.aip.platform.common.BaseEntity>> loader) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        List<? extends com.aip.platform.common.BaseEntity> entities = loader.apply(ids);
        Map<Long, String> names = new HashMap<>();
        for (com.aip.platform.common.BaseEntity entity : entities) {
            if (entity instanceof JiraSprint sprint) {
                names.put(sprint.getSprintId(), sprint.getName());
            } else if (entity instanceof JiraVersion version) {
                names.put(version.getVersionId(), version.getName());
            }
        }
        return names;
    }

    private static List<Long> collectIds(List<Long> raw) {
        return raw.stream().filter(java.util.Objects::nonNull).distinct().collect(Collectors.toList());
    }

    private static List<Long> splitIds(String raw) {
        if (StrUtil.isBlank(raw)) {
            return List.of();
        }
        List<Long> ids = new ArrayList<>();
        for (String s : raw.split(",")) {
            try {
                ids.add(Long.valueOf(s.trim()));
            } catch (NumberFormatException ignored) {
                // 非法 ID 忽略
            }
        }
        return ids;
    }

    private String joinVersionNames(String rawIds, Map<Long, String> names) {
        if (StrUtil.isBlank(rawIds)) {
            return "";
        }
        return Arrays.stream(rawIds.split(","))
                .map(String::trim)
                .filter(t -> !t.isEmpty())
                .map(t -> {
                    try {
                        return names.getOrDefault(Long.valueOf(t), t);
                    } catch (NumberFormatException e) {
                        return t;
                    }
                })
                .collect(Collectors.joining(","));
    }

    /** 批量回填标签名（label_ids 逗号分隔 → 名称逗号分隔） */
    private void fillLabelNames(List<JiraIssue> rows) {
        if (CollUtil.isEmpty(rows)) {
            return;
        }
        List<Long> labelIds = new ArrayList<>();
        for (JiraIssue row : rows) {
            labelIds.addAll(splitIds(row.getLabelIds()));
        }
        if (labelIds.isEmpty()) {
            return;
        }
        Map<Long, String> names = labelMapper.selectBatchIds(labelIds.stream().distinct()
                        .collect(Collectors.toList())).stream()
                .collect(Collectors.toMap(JiraLabel::getLabelId, JiraLabel::getName, (a, b) -> a));
        for (JiraIssue row : rows) {
            if (StrUtil.isNotBlank(row.getLabelIds())) {
                row.setLabelNames(Arrays.stream(row.getLabelIds().split(","))
                        .map(String::trim)
                        .filter(t -> !t.isEmpty())
                        .map(t -> {
                            try {
                                return names.getOrDefault(Long.valueOf(t), t);
                            } catch (NumberFormatException e) {
                                return t;
                            }
                        })
                        .collect(Collectors.joining(",")));
            }
        }
    }

    // ==================== 内部结构 ====================

    private static final class ImportContext {
        List<JiraIssueType> types = List.of();
        Map<String, Long> typeByName = Map.of();
        Map<String, Long> userByName = Map.of();
    }

    private static final class ParsedRow {
        String title;
        Long typeId;
        String priority;
        Long assigneeId;
        BigDecimal estimateHours;
        LocalDate dueDate;
        String description;
    }
}
