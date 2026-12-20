package com.aip.platform.jira.automation;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import com.aip.platform.common.BusinessException;
import com.aip.platform.common.SecurityUtils;
import com.aip.platform.jira.JiraConstants;
import com.aip.platform.jira.entity.JiraField;
import com.aip.platform.jira.entity.JiraIssue;
import com.aip.platform.jira.entity.JiraProjectMember;
import com.aip.platform.jira.entity.JiraStatus;
import com.aip.platform.jira.entity.JiraTransition;
import com.aip.platform.jira.mapper.JiraFieldMapper;
import com.aip.platform.jira.mapper.JiraIssueMapper;
import com.aip.platform.jira.mapper.JiraProjectMemberMapper;
import com.aip.platform.jira.mapper.JiraStatusMapper;
import com.aip.platform.jira.mapper.JiraTransitionMapper;
import com.aip.platform.jira.mapper.JiraWatcherMapper;
import com.aip.platform.jira.notify.JiraNotifyService;
import com.aip.platform.jira.service.IJiraFieldService;
import com.aip.platform.jira.service.IJiraProjectService;
import com.aip.platform.jira.vo.JiraFieldValueVO;
import com.aip.platform.workflow.engine.WorkflowEngine;
import com.aip.platform.workflow.entity.WfDefinition;
import com.aip.platform.workflow.entity.WfInstance;
import com.aip.platform.workflow.mapper.WfDefinitionMapper;
import com.aip.platform.workflow.mapper.WfInstanceMapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * JIRA 转迁规则服务（design D5 第一层：规则表校验链 + 第二层：转迁成功后触发工作流）
 *
 * <p>校验链顺序（spec：任一不满足即拒绝并返回首个失败原因）：
 * 规则存在 → 允许角色 → 条件表达式 → 必填字段。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class JiraTransitionService {

    /** 必填字段白名单（内置字段；自定义字段键经 jira_field 校验后放行） */
    private static final Set<String> REQUIRED_FIELD_WHITELIST = Set.of(
            "assignee_id", "priority", "title", "description", "due_date", "start_date",
            "estimate_hours", "label_ids", "component_id", "epic_id", "sprint_id",
            "fix_version_ids", "affected_version_ids");

    private static final Map<String, String> REQUIRED_FIELD_LABELS = Map.ofEntries(
            Map.entry("assignee_id", "经办人"), Map.entry("priority", "优先级"),
            Map.entry("title", "标题"), Map.entry("description", "描述"),
            Map.entry("due_date", "截止日期"), Map.entry("start_date", "开始日期"),
            Map.entry("estimate_hours", "预估工时"), Map.entry("label_ids", "标签"),
            Map.entry("component_id", "组件"), Map.entry("epic_id", "Epic"),
            Map.entry("sprint_id", "Sprint"), Map.entry("fix_version_ids", "修复版本"),
            Map.entry("affected_version_ids", "影响版本"));

    private final JiraTransitionMapper transitionMapper;
    private final JiraIssueMapper issueMapper;
    private final JiraStatusMapper statusMapper;
    private final JiraFieldMapper fieldMapper;
    private final JiraProjectMemberMapper memberMapper;
    private final JiraWatcherMapper watcherMapper;
    private final JiraNotifyService notifyService;
    private final IJiraProjectService projectService;
    private final IJiraFieldService fieldService;
    private final WfDefinitionMapper wfDefinitionMapper;
    private final WorkflowEngine workflowEngine;
    private final WfInstanceMapper wfInstanceMapper;
    /** 快照解析器：转迁触发的工作流走已发布快照（versioning spec 3.5） */
    private final com.aip.platform.workflow.snapshot.SnapshotResolver snapshotResolver;

    private final ObjectMapper objectMapper = new ObjectMapper();

    // ==================== 规则管理 ====================

    /**
     * 项目转迁规则列表（含起止状态名）
     */
    public List<JiraTransition> listTransitions(Long projectId) {
        if (projectId == null) {
            throw new BusinessException("项目ID不能为空");
        }
        projectService.assertProjectVisible(projectId);
        List<JiraTransition> rows = transitionMapper.selectByProject(projectId);
        rows.forEach(this::fillRequiredFieldList);
        return rows;
    }

    /**
     * Issue 当前状态的可用转迁（列表/详情页转迁按钮用；含必填字段解析）
     */
    public List<JiraTransition> availableTransitions(Long issueId) {
        JiraIssue issue = requireIssue(issueId);
        List<JiraTransition> rows = transitionMapper.selectFromStatus(issue.getProjectId(), issue.getStatusId());
        rows.forEach(this::fillRequiredFieldList);
        return rows;
    }

    /**
     * 新增规则（jira:workflow:edit + 项目管理员；校验状态归属/起止不同/不重复/条件合法/必填白名单/工作流已发布）
     */
    @Transactional(rollbackFor = Exception.class)
    public JiraTransition insertTransition(JiraTransition transition) {
        if (transition == null || transition.getProjectId() == null) {
            throw new BusinessException("所属项目不能为空");
        }
        projectService.assertProjectAdmin(transition.getProjectId());
        validate(transition, null);
        transition.setTransitionId(null);
        transitionMapper.insert(transition);
        return transition;
    }

    /**
     * 修改规则
     */
    @Transactional(rollbackFor = Exception.class)
    public int updateTransition(JiraTransition transition) {
        if (transition == null || transition.getTransitionId() == null) {
            throw new BusinessException("规则ID不能为空");
        }
        JiraTransition db = transitionMapper.selectById(transition.getTransitionId());
        if (db == null) {
            throw new BusinessException("转迁规则不存在或已被删除");
        }
        projectService.assertProjectAdmin(db.getProjectId());
        validate(transition, db);
        transition.setProjectId(null);
        return transitionMapper.updateById(transition);
    }

    /**
     * 批量删除规则
     */
    @Transactional(rollbackFor = Exception.class)
    public int deleteTransitions(List<Long> ids) {
        if (CollUtil.isEmpty(ids)) {
            throw new BusinessException("请选择要删除的规则");
        }
        int n = 0;
        for (Long id : ids) {
            JiraTransition db = transitionMapper.selectById(id);
            if (db == null) {
                continue;
            }
            projectService.assertProjectAdmin(db.getProjectId());
            n += transitionMapper.deleteById(id);
        }
        return n;
    }

    // ==================== 转迁校验链 ====================

    /**
     * 校验链：规则存在 → 允许角色 → 条件表达式 → 必填字段。
     *
     * @param effective 转迁后的有效视图（patch 值优先，缺省取库中值）
     * @return 命中的规则（供转迁成功后触发工作流用）
     */
    public JiraTransition checkTransition(Long projectId, Long fromStatusId, Long toStatusId,
                                          JiraIssue effective) {
        // 1. 规则存在
        JiraTransition rule = transitionMapper.selectTransition(projectId, fromStatusId, toStatusId);
        if (rule == null) {
            throw new BusinessException("状态转迁规则不存在：该状态间不允许此转迁");
        }
        // 2. 角色匹配（空 = 不限；超管视为项目管理员）
        if (StrUtil.isNotBlank(rule.getAllowedRoles())) {
            String role = currentRole(projectId);
            boolean allowed = role != null && splitRoles(rule.getAllowedRoles()).contains(role);
            if (!allowed) {
                throw new BusinessException("权限不足：该转迁仅「" + roleLabels(rule.getAllowedRoles()) + "」可执行");
            }
        }
        // 3. 条件表达式（保存时已校验合法，转迁时纯 Java 求值）
        if (StrUtil.isNotBlank(rule.getConditionExpr())) {
            JiraConditionExpr.Node node = JiraConditionExpr.parse(rule.getConditionExpr());
            if (!JiraConditionExpr.evaluate(node, effective)) {
                throw new BusinessException("转迁条件不满足：" + rule.getConditionExpr());
            }
        }
        // 4. 必填字段（含自定义字段，值取有效视图）
        for (String key : parseRequiredFields(rule.getRequiredFields())) {
            if (StrUtil.isBlank(requiredFieldValue(effective, key))) {
                throw new BusinessException(requiredMessage(key));
            }
        }
        return rule;
    }

    // ==================== 转迁触发工作流（design D5 第二层） ====================

    /**
     * 转迁成功后异步触发绑定的工作流；失败仅记通知，不影响已完成的转迁。
     * 实例业务单号 bizNo = JIRA-ISSUE-{issueId}（实例完成后回写，供运行实例列表追溯）。
     */
    public void triggerWorkflowAsync(JiraIssue issue, JiraTransition rule, String toStatusName) {
        if (rule == null || rule.getWorkflowDefId() == null) {
            return;
        }
        // 3.5（versioning）：JIRA 触发也走已发布快照，草稿修改不影响自动化行为
        WfDefinition definition;
        try {
            definition = snapshotResolver.resolveWorkflow(rule.getWorkflowDefId(), false);
        } catch (Exception e) {
            log.warn("[JIRA] 解析工作流快照失败 defId={} issueId={}：{}", rule.getWorkflowDefId(),
                    issue.getIssueId(), e.getMessage());
            notifyWorkflowFailure(issue, wfDefinitionMapper.selectById(rule.getWorkflowDefId()), null);
            return;
        }
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("issueId", issue.getIssueId());
        params.put("issueNo", issue.getIssueNo());
        params.put("title", issue.getTitle());
        params.put("toStatus", StrUtil.blankToDefault(toStatusName, ""));
        String bizNo = JiraConstants.WF_BIZ_NO_PREFIX + issue.getIssueId();
        try {
            workflowEngine.runAsync(definition, params).whenComplete((instance, err) -> {
                if (instance != null) {
                    patchBizNo(instance, bizNo);
                    if (WfInstance.STATUS_FAILED.equals(instance.getStatus())) {
                        notifyWorkflowFailure(issue, definition, instance);
                    }
                } else {
                    log.error("[JIRA] 转迁触发工作流异常 issueId={} defId={}：{}", issue.getIssueId(),
                            definition.getDefId(), err == null ? null : err.getMessage());
                    notifyWorkflowFailure(issue, definition, instance);
                }
            });
        } catch (Exception e) {
            // 引擎同步抛出（定义画布非法等）也仅记日志，不回滚转迁
            log.error("[JIRA] 转迁触发工作流提交失败 issueId={}：{}", issue.getIssueId(), e.getMessage());
        }
    }

    /** 实例落库后回写业务单号（引擎本身不写 bizNo，转迁触发统一由本模块补齐） */
    private void patchBizNo(WfInstance instance, String bizNo) {
        try {
            WfInstance patch = new WfInstance();
            patch.setInstanceId(instance.getInstanceId());
            patch.setBizNo(bizNo);
            wfInstanceMapper.updateById(patch);
        } catch (Exception e) {
            log.error("[JIRA] 回写工作流实例业务单号失败 instanceId={}：{}", instance.getInstanceId(), e.getMessage());
        }
    }

    /** 工作流失败通知：关注者 + 报告人 + 经办人 */
    private void notifyWorkflowFailure(JiraIssue issue, WfDefinition definition, WfInstance instance) {
        try {
            Set<Long> receivers = new LinkedHashSet<>(watcherMapper.selectWatcherUserIds(issue.getIssueId()));
            if (issue.getAssigneeId() != null) {
                receivers.add(issue.getAssigneeId());
            }
            if (issue.getReporterId() != null) {
                receivers.add(issue.getReporterId());
            }
            notifyService.notifyUsers(receivers, JiraConstants.EVENT_WORKFLOW_FAIL,
                    "「" + issue.getIssueNo() + "」触发的流程执行失败",
                    "Issue「" + issue.getIssueNo() + " " + StrUtil.nullToEmpty(issue.getTitle())
                            + "」转迁后触发的流程「" + StrUtil.nullToEmpty(definition.getDefName())
                            + "」执行失败" + (instance == null ? "" : "：" + StrUtil.nullToEmpty(instance.getErrorMsg()))
                            + "。转迁结果不受影响。",
                    issue.getIssueNo(), null);
        } catch (Exception e) {
            log.warn("[JIRA] 工作流失败通知发送失败 issueId={}：{}", issue.getIssueId(), e.getMessage());
        }
    }

    // ==================== 私有辅助 ====================

    /** 规则保存校验 */
    private void validate(JiraTransition transition, JiraTransition db) {
        Long projectId = transition.getProjectId() != null ? transition.getProjectId() : db.getProjectId();
        Long fromId = transition.getFromStatusId() != null ? transition.getFromStatusId() : db.getFromStatusId();
        Long toId = transition.getToStatusId() != null ? transition.getToStatusId() : db.getToStatusId();
        if (fromId == null || toId == null) {
            throw new BusinessException("起始与目标状态均不能为空");
        }
        requireStatus(fromId, projectId);
        requireStatus(toId, projectId);
        if (fromId.equals(toId)) {
            throw new BusinessException("起始状态与目标状态不能相同");
        }
        Long excludeId = db == null ? 0L : db.getTransitionId();
        if (transitionMapper.countPair(projectId, fromId, toId, excludeId) > 0) {
            throw new BusinessException("该起止状态间已存在转迁规则");
        }
        // 条件表达式：受限 DSL 校验（OR 1=1 等注入样例在此被拒）
        if (StrUtil.isNotBlank(transition.getConditionExpr())) {
            JiraConditionExpr.parse(transition.getConditionExpr());
        }
        // 必填字段：JSON 数组 + 白名单（内置 + 启用中的自定义字段键）
        for (String key : parseRequiredFields(transition.getRequiredFields())) {
            if (!isKnownRequiredField(key)) {
                throw new BusinessException("必填字段不合法：" + key);
            }
        }
        // 工作流绑定：定义须存在且已发布
        Long defId = transition.getWorkflowDefId() != null ? transition.getWorkflowDefId()
                : (db == null ? null : db.getWorkflowDefId());
        if (defId != null && defId > 0) {
            WfDefinition def = wfDefinitionMapper.selectById(defId);
            if (def == null) {
                throw new BusinessException("工作流定义不存在");
            }
            if (def.getStatus() == null || def.getStatus() != WfDefinition.STATUS_PUBLISHED) {
                throw new BusinessException("仅可绑定已发布的工作流定义");
            }
        } else {
            transition.setWorkflowDefId(null);
        }
        // 允许角色取值校验
        if (StrUtil.isNotBlank(transition.getAllowedRoles())) {
            for (String role : splitRoles(transition.getAllowedRoles())) {
                if (!JiraConstants.ROLE_ADMIN.equals(role) && !JiraConstants.ROLE_MEMBER.equals(role)
                        && !JiraConstants.ROLE_GUEST.equals(role)) {
                    throw new BusinessException("角色取值无效：" + role);
                }
            }
        }
        if (transition.getSort() == null) {
            transition.setSort(0);
        }
    }

    private JiraStatus requireStatus(Long statusId, Long projectId) {
        JiraStatus status = statusMapper.selectById(statusId);
        if (status == null || !status.getProjectId().equals(projectId)) {
            throw new BusinessException("状态不存在或不属于该项目：" + statusId);
        }
        return status;
    }

    private JiraIssue requireIssue(Long issueId) {
        if (issueId == null) {
            throw new BusinessException("Issue ID 不能为空");
        }
        JiraIssue q = new JiraIssue();
        q.setIssueId(issueId);
        List<JiraIssue> rows = issueMapper.selectIssueList(q,
                SecurityUtils.isSuperAdmin(), SecurityUtils.getUserId());
        if (rows.isEmpty()) {
            throw new BusinessException("Issue 不存在或已被删除");
        }
        return rows.get(0);
    }

    /** 当前用户在项目中的角色（超管视为 ADMIN；非成员返回 null） */
    private String currentRole(Long projectId) {
        if (SecurityUtils.isSuperAdmin()) {
            return JiraConstants.ROLE_ADMIN;
        }
        Long userId = SecurityUtils.getUserId();
        if (userId == null) {
            return null;
        }
        JiraProjectMember member = memberMapper.selectOne(new LambdaQueryWrapper<JiraProjectMember>()
                .eq(JiraProjectMember::getProjectId, projectId)
                .eq(JiraProjectMember::getUserId, userId)
                .last("LIMIT 1"));
        return member == null ? null : member.getRole();
    }

    private static List<String> splitRoles(String allowedRoles) {
        List<String> roles = new ArrayList<>();
        for (String s : allowedRoles.split(",")) {
            String t = s.trim().toUpperCase();
            if (!t.isEmpty()) {
                roles.add(t);
            }
        }
        return roles;
    }

    private static String roleLabels(String allowedRoles) {
        return splitRoles(allowedRoles).stream()
                .map(r -> switch (r) {
                    case JiraConstants.ROLE_ADMIN -> "项目管理员";
                    case JiraConstants.ROLE_MEMBER -> "项目成员";
                    default -> r;
                })
                .reduce((a, b) -> a + "/" + b)
                .orElse(allowedRoles);
    }

    /** requiredFields JSON 数组解析（非法 JSON / 非数组拒绝为空列表再由白名单兜底） */
    private List<String> parseRequiredFields(String requiredFields) {
        if (StrUtil.isBlank(requiredFields)) {
            return List.of();
        }
        try {
            List<String> list = objectMapper.readValue(requiredFields, new TypeReference<List<String>>() {
            });
            return list == null ? List.of() : list.stream().filter(StrUtil::isNotBlank).toList();
        } catch (Exception e) {
            throw new BusinessException("必填字段配置不合法（应为字段键 JSON 数组）");
        }
    }

    private void fillRequiredFieldList(JiraTransition row) {
        try {
            row.setRequiredFieldList(parseRequiredFields(row.getRequiredFields()));
        } catch (Exception e) {
            row.setRequiredFieldList(List.of());
        }
    }

    private boolean isKnownRequiredField(String key) {
        return REQUIRED_FIELD_WHITELIST.contains(key) || isCustomFieldKey(key);
    }

    private boolean isCustomFieldKey(String key) {
        Long cnt = fieldMapper.selectCount(new LambdaQueryWrapper<JiraField>()
                .eq(JiraField::getFieldKey, key)
                .eq(JiraField::getEnabled, 1));
        return cnt != null && cnt > 0;
    }

    /** 必填字段值（有效视图取值；自定义字段取提交值/现值） */
    private String requiredFieldValue(JiraIssue effective, String key) {
        String v = switch (key) {
            case "assignee_id" -> effective.getAssigneeId() == null ? null : String.valueOf(effective.getAssigneeId());
            case "priority" -> effective.getPriority();
            case "title" -> effective.getTitle();
            case "description" -> effective.getDescription();
            case "due_date" -> effective.getDueDate() == null ? null : effective.getDueDate().toString();
            case "start_date" -> effective.getStartDate() == null ? null : effective.getStartDate().toString();
            case "estimate_hours" -> effective.getEstimateHours() == null ? null : effective.getEstimateHours().toString();
            case "label_ids" -> effective.getLabelIds();
            case "component_id" -> effective.getComponentId() == null ? null : String.valueOf(effective.getComponentId());
            case "epic_id" -> effective.getEpicId() == null ? null : String.valueOf(effective.getEpicId());
            case "sprint_id" -> effective.getSprintId() == null ? null : String.valueOf(effective.getSprintId());
            case "fix_version_ids" -> effective.getFixVersionIds();
            case "affected_version_ids" -> effective.getAffectedVersionIds();
            default -> null;
        };
        if (v != null) {
            return v;
        }
        // 自定义字段：提交值优先，未提交取库中现值
        Long fieldId = customFieldId(key);
        if (fieldId != null) {
            if (effective.getFieldValues() != null) {
                for (JiraFieldValueVO fv : effective.getFieldValues()) {
                    if (fieldId.equals(fv.getFieldId())) {
                        return fv.getValue();
                    }
                }
            }
            for (JiraFieldValueVO fv : fieldService.resolveIssueValues(effective.getIssueId())) {
                if (fieldId.equals(fv.getFieldId())) {
                    return fv.getValue();
                }
            }
        }
        return null;
    }

    /** 自定义字段键 → 字段ID（不存在返回 null） */
    private Long customFieldId(String key) {
        JiraField field = fieldMapper.selectOne(new LambdaQueryWrapper<JiraField>()
                .eq(JiraField::getFieldKey, key)
                .last("LIMIT 1"));
        return field == null ? null : field.getFieldId();
    }

    private static String requiredMessage(String key) {
        String label = REQUIRED_FIELD_LABELS.getOrDefault(key, key);
        // spec 场景文案：请先指派经办人
        if ("assignee_id".equals(key)) {
            return "请先指派经办人";
        }
        return "请先填写必填字段：" + label;
    }
}
