package com.aip.platform.jira.automation;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import com.aip.platform.common.BusinessException;
import com.aip.platform.common.SecurityUtils;
import com.aip.platform.jira.JiraConstants;
import com.aip.platform.jira.entity.JiraChangeHistory;
import com.aip.platform.jira.entity.JiraComponent;
import com.aip.platform.jira.entity.JiraEpic;
import com.aip.platform.jira.entity.JiraIssue;
import com.aip.platform.jira.entity.JiraLabel;
import com.aip.platform.jira.entity.JiraSprint;
import com.aip.platform.jira.entity.JiraStatus;
import com.aip.platform.jira.entity.JiraVersion;
import com.aip.platform.jira.mapper.JiraChangeHistoryMapper;
import com.aip.platform.jira.mapper.JiraComponentMapper;
import com.aip.platform.jira.mapper.JiraEpicMapper;
import com.aip.platform.jira.mapper.JiraLabelMapper;
import com.aip.platform.jira.mapper.JiraSprintMapper;
import com.aip.platform.jira.mapper.JiraStatusMapper;
import com.aip.platform.jira.mapper.JiraVersionMapper;
import com.aip.platform.jira.service.IJiraFieldService;
import com.aip.platform.jira.vo.JiraFieldValueVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * JIRA Issue 变更历史服务（字段级留痕，design D2 jira_change_history）
 *
 * <p>状态/经办人/优先级/标题/描述/标签/组件/Epic/Sprint/版本/自定义字段变更时写
 * old_value/new_value（展示值）/operator/source(LIST/BOARD/BULK/AUTOMATION/IMPORT)。</p>
 */
@Service
@RequiredArgsConstructor
public class JiraChangeHistoryService {

    private static final int VALUE_MAX = 2000;

    /** 优先级展示标签（历史值用中文，spec：优先级：中 → 高） */
    private static final Map<String, String> PRIORITY_LABELS = Map.of(
            "HIGHEST", "最高", "HIGH", "高", "MEDIUM", "中", "LOW", "低", "LOWEST", "最低");

    private final JiraChangeHistoryMapper historyMapper;
    private final JiraStatusMapper statusMapper;
    private final JiraEpicMapper epicMapper;
    private final JiraComponentMapper componentMapper;
    private final JiraLabelMapper labelMapper;
    private final JiraSprintMapper sprintMapper;
    private final JiraVersionMapper versionMapper;
    private final IJiraFieldService fieldService;

    /**
     * Issue 变更历史（时间倒序）
     */
    public List<JiraChangeHistory> selectByIssue(Long issueId) {
        if (issueId == null) {
            throw new BusinessException("Issue ID 不能为空");
        }
        List<JiraChangeHistory> rows = historyMapper.selectByIssue(issueId);
        for (JiraChangeHistory row : rows) {
            row.setSourceLabel(JiraConstants.SOURCE_LABELS.getOrDefault(row.getSource(), row.getSource()));
        }
        return rows;
    }

    /**
     * 单字段留痕（桥接/特殊链路复用，如 Issue 关联/解绑工作任务）
     *
     * @param source 变更来源：LIST/BOARD/BULK/AUTOMATION/IMPORT
     */
    public void recordManualChange(Long issueId, String fieldName, String oldValue, String newValue, String source) {
        if (issueId == null) {
            throw new BusinessException("Issue ID 不能为空");
        }
        historyMapper.insert(row(issueId, fieldName,
                StrUtil.blankToDefault(SecurityUtils.getUsername(), "system"), source, oldValue, newValue));
    }

    /**
     * 记录一次 Issue 更新的字段级变更（db 为库中旧值，patch 为本次提交的非空字段，
     * customBefore 为更新前自定义字段快照，更新后值内部重查）
     *
     * @param source 变更来源：LIST/BOARD/BULK/AUTOMATION/IMPORT
     */
    public void recordIssueChanges(JiraIssue db, JiraIssue patch, List<JiraFieldValueVO> customBefore,
                                   String source) {
        List<JiraChangeHistory> changes = new ArrayList<>();
        String operator = StrUtil.blankToDefault(SecurityUtils.getUsername(), "system");

        // 状态
        if (patch.getStatusId() != null && !patch.getStatusId().equals(db.getStatusId())) {
            changes.add(row(db.getIssueId(), "状态", operator, source,
                    statusName(db.getStatusId()), statusName(patch.getStatusId())));
        }
        // 经办人
        if (patch.getAssigneeId() != null && !patch.getAssigneeId().equals(db.getAssigneeId())) {
            changes.add(row(db.getIssueId(), "经办人", operator, source,
                    db.getAssigneeName(), StrUtil.blankToDefault(patch.getAssigneeName(), patch.getAssigneeId().toString())));
        }
        // 优先级
        if (StrUtil.isNotBlank(patch.getPriority()) && !patch.getPriority().equals(db.getPriority())) {
            changes.add(row(db.getIssueId(), "优先级", operator, source,
                    priorityLabel(db.getPriority()), priorityLabel(patch.getPriority())));
        }
        // 标题
        if (patch.getTitle() != null && !patch.getTitle().equals(db.getTitle())) {
            changes.add(row(db.getIssueId(), "标题", operator, source, db.getTitle(), patch.getTitle()));
        }
        // 描述
        if (patch.getDescription() != null && !Objects.equals(patch.getDescription(), db.getDescription())) {
            changes.add(row(db.getIssueId(), "描述", operator, source,
                    truncate(db.getDescription()), truncate(patch.getDescription())));
        }
        // 标签
        if (patch.getLabelIds() != null && !patch.getLabelIds().equals(db.getLabelIds())) {
            changes.add(row(db.getIssueId(), "标签", operator, source,
                    labelNames(db.getLabelIds()), labelNames(patch.getLabelIds())));
        }
        // 组件
        if (patch.getComponentId() != null && !patch.getComponentId().equals(db.getComponentId())) {
            changes.add(row(db.getIssueId(), "组件", operator, source,
                    componentName(db.getComponentId()), componentName(patch.getComponentId())));
        }
        // Epic
        if (patch.getEpicId() != null && !patch.getEpicId().equals(db.getEpicId())) {
            changes.add(row(db.getIssueId(), "Epic", operator, source,
                    epicName(db.getEpicId()), epicName(patch.getEpicId())));
        }
        // Sprint
        if (patch.getSprintId() != null && !patch.getSprintId().equals(db.getSprintId())) {
            changes.add(row(db.getIssueId(), "Sprint", operator, source,
                    sprintName(db.getSprintId()), sprintName(patch.getSprintId())));
        }
        // 版本（任务组 8：留痕展示版本名称，非法/已删除 ID 回退原值）
        if (patch.getFixVersionIds() != null && !patch.getFixVersionIds().equals(db.getFixVersionIds())) {
            changes.add(row(db.getIssueId(), "修复版本", operator, source,
                    versionNames(db.getFixVersionIds()), versionNames(patch.getFixVersionIds())));
        }
        if (patch.getAffectedVersionIds() != null
                && !patch.getAffectedVersionIds().equals(db.getAffectedVersionIds())) {
            changes.add(row(db.getIssueId(), "影响版本", operator, source,
                    versionNames(db.getAffectedVersionIds()), versionNames(patch.getAffectedVersionIds())));
        }
        // 预估工时（任务组 9.1：修改预估写入变更历史，展示值带单位）
        if (patch.getEstimateHours() != null && !patch.getEstimateHours().equals(db.getEstimateHours())) {
            changes.add(row(db.getIssueId(), "预估工时", operator, source,
                    hoursLabel(db.getEstimateHours()), hoursLabel(patch.getEstimateHours())));
        }
        // 剩余工时（登记扣减/手动调整留痕，remaining_after 变化可追溯）
        if (patch.getRemainingHours() != null && !patch.getRemainingHours().equals(db.getRemainingHours())) {
            changes.add(row(db.getIssueId(), "剩余工时", operator, source,
                    hoursLabel(db.getRemainingHours()), hoursLabel(patch.getRemainingHours())));
        }

        // 自定义字段（更新前快照 vs 更新后重查）
        if (customBefore != null) {
            Map<Long, JiraFieldValueVO> before = customBefore.stream()
                    .collect(Collectors.toMap(JiraFieldValueVO::getFieldId, v -> v, (a, b) -> a));
            for (JiraFieldValueVO after : fieldService.resolveIssueValues(db.getIssueId())) {
                JiraFieldValueVO old = before.get(after.getFieldId());
                String oldVal = old == null ? "" : StrUtil.blankToDefault(old.getDisplay(), old.getValue());
                String newVal = StrUtil.blankToDefault(after.getDisplay(), after.getValue());
                if (!Objects.equals(emptyIfBlank(oldVal), emptyIfBlank(newVal))) {
                    changes.add(row(db.getIssueId(), after.getName() == null ? "自定义字段" : after.getName(),
                            operator, source, oldVal, newVal));
                }
            }
        }

        for (JiraChangeHistory change : changes) {
            historyMapper.insert(change);
        }
    }

    /**
     * 记录自动化动作失败（spec：动作失败不影响触发事件本身，失败被记录）
     */
    public void recordAutomationFailure(Long issueId, String ruleName, String error) {
        JiraChangeHistory failure = new JiraChangeHistory();
        failure.setIssueId(issueId);
        failure.setFieldName("自动化规则");
        failure.setOldValue(ruleName);
        failure.setNewValue(truncate("执行失败：" + StrUtil.blankToDefault(error, "未知错误")));
        failure.setOperator(StrUtil.blankToDefault(SecurityUtils.getUsername(), "system"));
        failure.setSource(JiraConstants.SOURCE_AUTOMATION);
        historyMapper.insert(failure);
    }

    // ==================== 私有辅助 ====================

    private JiraChangeHistory row(Long issueId, String fieldName, String operator, String source,
                                  String oldValue, String newValue) {
        JiraChangeHistory history = new JiraChangeHistory();
        history.setIssueId(issueId);
        history.setFieldName(fieldName);
        history.setOldValue(truncate(oldValue));
        history.setNewValue(truncate(newValue));
        history.setOperator(operator);
        history.setSource(StrUtil.blankToDefault(source, JiraConstants.SOURCE_LIST));
        return history;
    }

    private String statusName(Long statusId) {
        if (statusId == null) {
            return null;
        }
        JiraStatus status = statusMapper.selectById(statusId);
        return status == null ? String.valueOf(statusId) : status.getName();
    }

    private String priorityLabel(String priority) {
        return PRIORITY_LABELS.getOrDefault(priority, priority);
    }

    private String labelNames(String labelIds) {
        if (StrUtil.isBlank(labelIds)) {
            return null;
        }
        List<Long> ids = new ArrayList<>();
        for (String s : labelIds.split(",")) {
            try {
                ids.add(Long.valueOf(s.trim()));
            } catch (NumberFormatException ignored) {
                // 非法 ID 忽略
            }
        }
        if (ids.isEmpty()) {
            return labelIds;
        }
        return labelMapper.selectBatchIds(ids).stream()
                .map(JiraLabel::getName)
                .collect(Collectors.joining(","));
    }

    private String componentName(Long componentId) {
        if (componentId == null) {
            return null;
        }
        JiraComponent component = componentMapper.selectById(componentId);
        return component == null ? String.valueOf(componentId) : component.getName();
    }

    private String epicName(Long epicId) {
        if (epicId == null) {
            return null;
        }
        JiraEpic epic = epicMapper.selectById(epicId);
        return epic == null ? String.valueOf(epicId) : epic.getName();
    }

    private String sprintName(Long sprintId) {
        if (sprintId == null) {
            return null;
        }
        JiraSprint sprint = sprintMapper.selectById(sprintId);
        return sprint == null ? String.valueOf(sprintId) : sprint.getName();
    }

    /** 逗号版本 ID → 逗号版本名称（解析失败的 ID 原样保留） */
    private String versionNames(String versionIds) {
        if (StrUtil.isBlank(versionIds)) {
            return null;
        }
        List<Long> ids = new ArrayList<>();
        List<String> raws = new ArrayList<>();
        for (String s : versionIds.split(",")) {
            String t = s.trim();
            if (t.isEmpty()) {
                continue;
            }
            raws.add(t);
            try {
                ids.add(Long.valueOf(t));
            } catch (NumberFormatException ignored) {
                // 非法 ID 忽略
            }
        }
        if (ids.isEmpty()) {
            return versionIds;
        }
        Map<Long, String> names = versionMapper.selectBatchIds(ids).stream()
                .collect(Collectors.toMap(JiraVersion::getVersionId, JiraVersion::getName, (a, b) -> a));
        return raws.stream().map(t -> {
            try {
                return names.getOrDefault(Long.valueOf(t), t);
            } catch (NumberFormatException e) {
                return t;
            }
        }).collect(Collectors.joining(","));
    }

    private static String truncate(String s) {
        if (s == null) {
            return null;
        }
        String t = s.length() <= VALUE_MAX ? s : s.substring(0, VALUE_MAX);
        return StrUtil.blankToDefault(t, null);
    }

    /** 工时展示值：8 → "8h"、2.5 → "2.5h"、空 → null */
    private static String hoursLabel(java.math.BigDecimal hours) {
        if (hours == null) {
            return null;
        }
        return hours.stripTrailingZeros().toPlainString() + "h";
    }

    private static String emptyIfBlank(String s) {
        return StrUtil.isBlank(s) ? "" : s.trim();
    }

    /** 供批量/看板链路复用：空集合快速返回 */
    public boolean hasChanges(List<JiraChangeHistory> changes) {
        return CollUtil.isNotEmpty(changes);
    }
}
