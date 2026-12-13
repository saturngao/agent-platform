package com.aip.platform.jira.automation;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import com.aip.platform.common.BusinessException;
import com.aip.platform.common.SecurityUtils;
import com.aip.platform.jira.JiraConstants;
import com.aip.platform.jira.entity.JiraAutomationRule;
import com.aip.platform.jira.entity.JiraIssue;
import com.aip.platform.jira.mapper.JiraAutomationRuleMapper;
import com.aip.platform.jira.mapper.JiraIssueMapper;
import com.aip.platform.jira.mapper.JiraStatusMapper;
import com.aip.platform.jira.mapper.JiraWatcherMapper;
import com.aip.platform.jira.notify.JiraNotifyService;
import com.aip.platform.jira.service.IJiraIssueService;
import com.aip.platform.jira.service.IJiraProjectService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * JIRA 自动化规则执行器（design D1 automation/ 包）
 *
 * <p>四类触发器（CREATED/TRANSITIONED/ASSIGNED/COMMENTED）+ 四类动作
 * （SET_FIELD/TRANSITION/NOTIFY/WEBHOOK）；condition JSON 过滤；动作失败不影响
 * 触发事件本身且失败被记录（jira_change_history source=AUTOMATION）。
 * 自动化动作引发的更新走 Issue 更新链路，历史来源为 AUTOMATION；
 * AUTOMATION 来源的更新不再触发自动化（环路保护）。</p>
 */
@Slf4j
@Service
public class JiraAutomationService {

    private final JiraAutomationRuleMapper ruleMapper;
    private final JiraIssueMapper issueMapper;
    private final JiraStatusMapper statusMapper;
    private final JiraWatcherMapper watcherMapper;
    private final JiraNotifyService notifyService;
    private final JiraChangeHistoryService historyService;
    private final JiraWebhookService webhookService;
    private final IJiraProjectService projectService;
    private final IJiraIssueService issueService;
    private final ObjectMapper objectMapper;

    public JiraAutomationService(JiraAutomationRuleMapper ruleMapper,
                                 JiraIssueMapper issueMapper,
                                 JiraStatusMapper statusMapper,
                                 JiraWatcherMapper watcherMapper,
                                 JiraNotifyService notifyService,
                                 JiraChangeHistoryService historyService,
                                 JiraWebhookService webhookService,
                                 IJiraProjectService projectService,
                                 @Lazy IJiraIssueService issueService,
                                 ObjectMapper objectMapper) {
        this.ruleMapper = ruleMapper;
        this.issueMapper = issueMapper;
        this.statusMapper = statusMapper;
        this.watcherMapper = watcherMapper;
        this.notifyService = notifyService;
        this.historyService = historyService;
        this.webhookService = webhookService;
        this.projectService = projectService;
        this.issueService = issueService;
        this.objectMapper = objectMapper;
    }

    // ==================== 规则管理 ====================

    /**
     * 项目规则列表
     */
    public List<JiraAutomationRule> listRules(Long projectId) {
        if (projectId == null) {
            throw new BusinessException("项目ID不能为空");
        }
        projectService.assertProjectVisible(projectId);
        return ruleMapper.selectByProject(projectId);
    }

    /**
     * 新增规则（jira:automation:edit + 项目管理员；校验触发器/条件/动作 JSON）
     */
    @Transactional(rollbackFor = Exception.class)
    public JiraAutomationRule insertRule(JiraAutomationRule rule) {
        if (rule == null || rule.getProjectId() == null) {
            throw new BusinessException("所属项目不能为空");
        }
        projectService.assertProjectAdmin(rule.getProjectId());
        validate(rule);
        rule.setRuleId(null);
        if (rule.getEnabled() == null) {
            rule.setEnabled(1);
        }
        ruleMapper.insert(rule);
        return rule;
    }

    /**
     * 修改规则（名称/条件/动作/启停）
     */
    @Transactional(rollbackFor = Exception.class)
    public int updateRule(JiraAutomationRule rule) {
        if (rule == null || rule.getRuleId() == null) {
            throw new BusinessException("规则ID不能为空");
        }
        JiraAutomationRule db = ruleMapper.selectById(rule.getRuleId());
        if (db == null) {
            throw new BusinessException("自动化规则不存在或已被删除");
        }
        projectService.assertProjectAdmin(db.getProjectId());
        JiraAutomationRule merged = new JiraAutomationRule();
        merged.setProjectId(db.getProjectId());
        merged.setTrigger(StrUtil.blankToDefault(rule.getTrigger(), db.getTrigger()));
        merged.setConditionJson(rule.getConditionJson() != null ? rule.getConditionJson() : db.getConditionJson());
        merged.setActionJson(StrUtil.blankToDefault(rule.getActionJson(), db.getActionJson()));
        validate(merged);
        rule.setProjectId(null);
        return ruleMapper.updateById(rule);
    }

    /**
     * 启停
     */
    public int toggleRule(Long ruleId, boolean enabled) {
        JiraAutomationRule db = requireRule(ruleId);
        projectService.assertProjectAdmin(db.getProjectId());
        JiraAutomationRule patch = new JiraAutomationRule();
        patch.setRuleId(ruleId);
        patch.setEnabled(enabled ? 1 : 0);
        return ruleMapper.updateById(patch);
    }

    /**
     * 批量删除
     */
    @Transactional(rollbackFor = Exception.class)
    public int deleteRules(List<Long> ids) {
        if (CollUtil.isEmpty(ids)) {
            throw new BusinessException("请选择要删除的规则");
        }
        int n = 0;
        for (Long id : ids) {
            JiraAutomationRule db = requireRule(id);
            projectService.assertProjectAdmin(db.getProjectId());
            n += ruleMapper.deleteById(id);
        }
        return n;
    }

    // ==================== 触发入口（Issue 更新链路调用） ====================

    /**
     * Issue 创建触发
     */
    public void fireCreated(JiraIssue issue) {
        fire(JiraConstants.TRIGGER_CREATED, issue);
    }

    /**
     * 状态转迁触发（fromName/toName 供通知文案）
     */
    public void fireTransitioned(JiraIssue issue, String fromStatusName, String toStatusName) {
        fire(JiraConstants.TRIGGER_TRANSITIONED, issue);
    }

    /**
     * 指派变更触发（spec 场景：指派即转迁）
     */
    public void fireAssigned(JiraIssue issue) {
        fire(JiraConstants.TRIGGER_ASSIGNED, issue);
    }

    /**
     * 评论添加触发
     */
    public void fireCommented(JiraIssue issue) {
        fire(JiraConstants.TRIGGER_COMMENTED, issue);
    }

    // ==================== 执行器 ====================

    private void fire(String trigger, JiraIssue issue) {
        try {
            List<JiraAutomationRule> rules = ruleMapper.selectEnabledByTrigger(issue.getProjectId(), trigger);
            if (CollUtil.isEmpty(rules)) {
                return;
            }
            // 用库中 Issue（含展示名列）评估条件与执行动作
            JiraIssue db = loadIssue(issue.getIssueId());
            if (db == null) {
                return;
            }
            for (JiraAutomationRule rule : rules) {
                executeRule(rule, db);
            }
        } catch (Exception e) {
            // 触发事件本身不受自动化失败影响
            log.error("[JIRA] 自动化触发执行失败 trigger={} issueId={}：{}", trigger, issue.getIssueId(), e.getMessage());
        }
    }

    private void executeRule(JiraAutomationRule rule, JiraIssue issue) {
        if (!matchConditions(rule, issue)) {
            return;
        }
        try {
            JsonNode action = objectMapper.readTree(rule.getActionJson());
            String type = action.path("action").asText("").trim().toUpperCase();
            switch (type) {
                case JiraConstants.ACTION_SET_FIELD -> applySetField(issue, action);
                case JiraConstants.ACTION_TRANSITION -> applyTransition(issue, action);
                case JiraConstants.ACTION_NOTIFY -> applyNotify(issue, rule, action);
                case JiraConstants.ACTION_WEBHOOK -> applyWebhook(issue, rule);
                default -> throw new BusinessException("未知动作类型：" + type);
            }
        } catch (BusinessException e) {
            historyService.recordAutomationFailure(issue.getIssueId(), rule.getName(), e.getMessage());
            log.warn("[JIRA] 自动化规则「{}」执行失败 issueId={}：{}", rule.getName(), issue.getIssueId(), e.getMessage());
        } catch (Exception e) {
            historyService.recordAutomationFailure(issue.getIssueId(), rule.getName(),
                    e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
            log.error("[JIRA] 自动化规则「{}」执行异常 issueId={}：{}", rule.getName(), issue.getIssueId(), e.getMessage());
        }
    }

    /** condition JSON 过滤：{"conditions":[{field,operator,value}]}，operator 支持 = / != / EMPTY / NOT_EMPTY */
    private boolean matchConditions(JiraAutomationRule rule, JiraIssue issue) {
        if (StrUtil.isBlank(rule.getConditionJson())) {
            return true;
        }
        try {
            JsonNode root = objectMapper.readTree(rule.getConditionJson());
            JsonNode conditions = root.path("conditions");
            if (!conditions.isArray() || conditions.isEmpty()) {
                return true;
            }
            Map<String, String> values = JiraConditionExpr.issueValues(issue);
            for (JsonNode cond : conditions) {
                String field = cond.path("field").asText("").toLowerCase();
                String operator = cond.path("operator").asText("=").trim().toUpperCase();
                String value = cond.path("value").asText("");
                if (field.isEmpty() || !JiraConditionExpr.FIELDS.contains(field)) {
                    // 非白名单字段视为不匹配（规则校验时已拦截）
                    return false;
                }
                String actual = values.get(field);
                boolean result;
                switch (operator) {
                    case "EMPTY", "IS_EMPTY" -> result = StrUtil.isBlank(actual);
                    case "NOT_EMPTY", "IS_NOT_EMPTY" -> result = StrUtil.isNotBlank(actual);
                    case "=", "EQ" -> result = actual != null && actual.trim().equalsIgnoreCase(value.trim());
                    case "!=", "NE" -> result = actual != null && !actual.trim().equalsIgnoreCase(value.trim());
                    default -> {
                        return false;
                    }
                }
                if (!result) {
                    return false;
                }
            }
            return true;
        } catch (Exception e) {
            log.warn("[JIRA] 自动化条件解析失败 ruleId={}：{}", rule.getRuleId(), e.getMessage());
            return false;
        }
    }

    // ==================== 四类动作 ====================

    /** 设置字段值：{"action":"SET_FIELD","field":"priority","value":"HIGH"} */
    private void applySetField(JiraIssue issue, JsonNode action) {
        String field = action.path("field").asText("");
        String value = action.path("value").asText("");
        JiraIssue patch = new JiraIssue();
        patch.setIssueId(issue.getIssueId());
        patch.setChangeSource(JiraConstants.SOURCE_AUTOMATION);
        switch (field.toLowerCase()) {
            case "priority" -> patch.setPriority(value.trim().toUpperCase());
            case "assignee_id" -> patch.setAssigneeId(Long.valueOf(value.trim()));
            case "title" -> patch.setTitle(value);
            case "epic_id" -> patch.setEpicId(Long.valueOf(value.trim()));
            case "sprint_id" -> patch.setSprintId(Long.valueOf(value.trim()));
            case "component_id" -> patch.setComponentId(Long.valueOf(value.trim()));
            case "label_ids" -> patch.setLabelIds(value.trim());
            default -> throw new BusinessException("SET_FIELD 不支持的字段：" + field);
        }
        issueService.updateIssue(patch);
    }

    /** 转迁状态：{"action":"TRANSITION","statusId":12} 或 {"action":"TRANSITION","statusName":"进行中"} */
    private void applyTransition(JiraIssue issue, JsonNode action) {
        JiraIssue patch = new JiraIssue();
        patch.setIssueId(issue.getIssueId());
        patch.setChangeSource(JiraConstants.SOURCE_AUTOMATION);
        Long statusId = action.hasNonNull("statusId") ? action.get("statusId").asLong() : null;
        if (statusId == null) {
            String statusName = action.path("statusName").asText("");
            if (StrUtil.isBlank(statusName)) {
                throw new BusinessException("TRANSITION 动作缺少 statusId/statusName");
            }
            statusId = statusMapper.selectStatusIdByName(issue.getProjectId(), statusName.trim());
            if (statusId == null) {
                throw new BusinessException("状态不存在：" + statusName);
            }
        }
        patch.setStatusId(statusId);
        issueService.updateIssue(patch);
    }

    /** 发送通知：{"action":"NOTIFY","content":"..."} */
    private void applyNotify(JiraIssue issue, JiraAutomationRule rule, JsonNode action) {
        String content = action.path("content").asText("");
        Set<Long> receivers = new java.util.LinkedHashSet<>(
                watcherMapper.selectWatcherUserIds(issue.getIssueId()));
        if (issue.getAssigneeId() != null) {
            receivers.add(issue.getAssigneeId());
        }
        if (issue.getReporterId() != null) {
            receivers.add(issue.getReporterId());
        }
        notifyService.notifyUsers(receivers, "AUTOMATION",
                "自动化规则「" + rule.getName() + "」",
                "「" + issue.getIssueNo() + " " + StrUtil.nullToEmpty(issue.getTitle()) + "」"
                        + (StrUtil.isBlank(content) ? "触发自动化规则" : content),
                issue.getIssueNo(), null);
    }

    /** 调用 webhook：项目内全部启用的 webhook */
    private void applyWebhook(JiraIssue issue, JiraAutomationRule rule) {
        webhookService.dispatchAutomation(issue.getProjectId(), issue,
                "自动化规则「" + rule.getName() + "」触发");
    }

    // ==================== 私有辅助 ====================

    private void validate(JiraAutomationRule rule) {
        if (StrUtil.isBlank(rule.getName())) {
            throw new BusinessException("规则名称不能为空");
        }
        String trigger = rule.getTrigger() == null ? "" : rule.getTrigger().trim().toUpperCase();
        if (!JiraConstants.AUTOMATION_TRIGGERS.contains(trigger)) {
            throw new BusinessException("触发器不合法：" + trigger + "（可选 CREATED/TRANSITIONED/ASSIGNED/COMMENTED）");
        }
        rule.setTrigger(trigger);
        // 条件 JSON 结构校验
        if (StrUtil.isNotBlank(rule.getConditionJson())) {
            try {
                JsonNode root = objectMapper.readTree(rule.getConditionJson());
                JsonNode conditions = root.path("conditions");
                if (root.isObject() && conditions.isArray()) {
                    for (JsonNode cond : conditions) {
                        String field = cond.path("field").asText("").toLowerCase();
                        if (!JiraConditionExpr.FIELDS.contains(field)) {
                            throw new BusinessException("条件字段不在白名单：" + field);
                        }
                    }
                }
            } catch (BusinessException e) {
                throw e;
            } catch (Exception e) {
                throw new BusinessException("条件 JSON 不合法（应为 {\"conditions\":[{field,operator,value}]}）");
            }
        }
        // 动作 JSON 校验
        if (StrUtil.isBlank(rule.getActionJson())) {
            throw new BusinessException("动作不能为空");
        }
        try {
            JsonNode action = objectMapper.readTree(rule.getActionJson());
            String type = action.path("action").asText("").trim().toUpperCase();
            if (!JiraConstants.AUTOMATION_ACTIONS.contains(type)) {
                throw new BusinessException("动作类型不合法：" + type + "（可选 SET_FIELD/TRANSITION/NOTIFY/WEBHOOK）");
            }
            if (JiraConstants.ACTION_SET_FIELD.equals(type) && StrUtil.isBlank(action.path("field").asText())) {
                throw new BusinessException("SET_FIELD 动作必须指定字段");
            }
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            throw new BusinessException("动作 JSON 不合法（应为 {\"action\":\"...\",...}）");
        }
    }

    private JiraAutomationRule requireRule(Long ruleId) {
        JiraAutomationRule rule = ruleMapper.selectById(ruleId);
        if (rule == null) {
            throw new BusinessException("自动化规则不存在或已被删除");
        }
        return rule;
    }

    /** 库中 Issue（含联查展示名，条件取值口径与条件表达式一致） */
    private JiraIssue loadIssue(Long issueId) {
        JiraIssue q = new JiraIssue();
        q.setIssueId(issueId);
        List<JiraIssue> rows = issueMapper.selectIssueList(q,
                SecurityUtils.isSuperAdmin(), SecurityUtils.getUserId());
        return rows.isEmpty() ? null : rows.get(0);
    }
}
