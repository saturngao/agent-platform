package com.aip.platform.jira.service.impl;

import cn.hutool.core.util.StrUtil;
import com.aip.platform.common.BusinessException;
import com.aip.platform.common.SecurityUtils;
import com.aip.platform.jira.JiraConstants;
import com.aip.platform.jira.entity.JiraIssue;
import com.aip.platform.jira.entity.JiraProject;
import com.aip.platform.jira.entity.JiraWorklog;
import com.aip.platform.jira.mapper.JiraIssueMapper;
import com.aip.platform.jira.mapper.JiraWorklogMapper;
import com.aip.platform.jira.service.IJiraProjectService;
import com.aip.platform.jira.service.IJiraWorklogService;
import com.aip.platform.jira.util.JiraValidators;
import com.aip.platform.jira.vo.JiraWorklogQuery;
import com.aip.platform.system.service.ISysConfigService;
import com.aip.platform.work.entity.WorkLog;
import com.aip.platform.work.service.IWorkLogService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * JIRA 工时业务实现（任务组 9，design D8 单向桥接）
 *
 * <p>剩余工时语义：登记时用户可手动确认/调整（body.remainingAfter），缺省自动从
 * Issue 剩余工时中扣减本次耗时（下限 0）；Issue 未跟踪剩余（remaining_hours 为空）且
 * 未手动指定时 remaining_after 留空。编辑重算差额 = 撤销旧值影响再应用新值。</p>
 *
 * <p>work 桥接：仅在「登记成功且系统参数 jira.worklog.sync 开启」时进程内调用既有
 * {@link IWorkLogService} 落一条日志（taskId=Issue 桥接的 work_task 可空），回写
 * synced_work_log_id；编辑/删除不反向改日志，正向差额按新同步记录处理；
 * 关闭期间产生的登记不回补（spec time-tracking 同步开关）。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class JiraWorklogServiceImpl implements IJiraWorklogService {

    /** 耗时上限（DECIMAL(6,1)） */
    private static final BigDecimal HOURS_MAX = new BigDecimal("99999.9");

    /** 同步日志类型（work_log.log_type：非任务类其他工作） */
    private static final String SYNC_LOG_TYPE = "OTHER";

    private final JiraWorklogMapper worklogMapper;
    private final JiraIssueMapper issueMapper;
    private final IJiraProjectService projectService;
    private final ISysConfigService configService;
    private final IWorkLogService workLogService;

    // ==================== 登记 ====================

    @Override
    @Transactional(rollbackFor = Exception.class)
    public JiraWorklog addWorklog(JiraWorklog worklog) {
        if (worklog == null || worklog.getIssueId() == null) {
            throw new BusinessException("Issue ID 不能为空");
        }
        if (worklog.getWorkDate() == null) {
            throw new BusinessException("工作日期不能为空");
        }
        if (StrUtil.isBlank(worklog.getNote())) {
            throw new BusinessException("工作说明不能为空");
        }
        JiraValidators.assertSpentHours(worklog.getHoursSpent());

        JiraIssue issue = requireIssue(worklog.getIssueId());
        JiraProject project = projectService.requireProject(issue.getProjectId());
        if (JiraConstants.PROJECT_ARCHIVED.equals(project.getStatus())) {
            throw new BusinessException("项目已归档，无法登记工时");
        }
        projectService.assertIssueWritable(issue.getProjectId());

        // 剩余工时：手动确认/调整优先，缺省自动扣减（下限 0）
        BigDecimal newRemaining = resolveRemainingAfter(
                issue.getRemainingHours(), worklog.getHoursSpent(), worklog.getRemainingAfter());
        worklog.setRemainingAfter(newRemaining);
        if (newRemaining != null) {
            updateIssueRemaining(issue, newRemaining);
        }

        worklog.setWorklogId(null);
        worklog.setSyncedWorkLogId(null);
        worklog.setSyncFlag(0);
        worklogMapper.insert(worklog);

        // 单向同步（失败不影响登记本身，记日志后继续）
        try {
            syncOnRegister(worklog, issue);
        } catch (Exception e) {
            log.warn("JIRA 工时同步 work_log 失败（登记不受影响）: worklogId={}, err={}",
                    worklog.getWorklogId(), e.getMessage());
        }
        return worklog;
    }

    // ==================== 编辑 ====================

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int editWorklog(JiraWorklog patch) {
        if (patch == null || patch.getWorklogId() == null) {
            throw new BusinessException("登记ID不能为空");
        }
        JiraWorklog db = requireWorklog(patch.getWorklogId());
        if (patch.getHoursSpent() != null) {
            JiraValidators.assertSpentHours(patch.getHoursSpent());
        }
        if (patch.getWorkDate() == null) {
            patch.setWorkDate(db.getWorkDate());
        }
        if (StrUtil.isBlank(patch.getNote())) {
            patch.setNote(db.getNote());
        } else if (patch.getNote().trim().isEmpty()) {
            throw new BusinessException("工作说明不能为空");
        }

        JiraIssue issue = requireIssue(db.getIssueId());
        JiraProject project = projectService.requireProject(issue.getProjectId());
        if (JiraConstants.PROJECT_ARCHIVED.equals(project.getStatus())) {
            throw new BusinessException("项目已归档，无法编辑工时");
        }
        projectService.assertIssueWritable(issue.getProjectId());

        BigDecimal newHours = patch.getHoursSpent() != null ? patch.getHoursSpent() : db.getHoursSpent();
        // 重算差额：撤销旧值影响再应用新值（手动确认/调整优先，下限 0）
        BigDecimal newRemaining = patch.getRemainingAfter() != null
                ? clampZero(patch.getRemainingAfter())
                : issue.getRemainingHours() == null ? null
                : clampZero(issue.getRemainingHours().add(db.getHoursSpent()).subtract(newHours));

        JiraWorklog update = new JiraWorklog();
        update.setWorklogId(db.getWorklogId());
        update.setWorkDate(patch.getWorkDate());
        update.setHoursSpent(newHours);
        update.setNote(patch.getNote());
        update.setRemainingAfter(newRemaining);
        int rows = worklogMapper.updateById(update);
        if (newRemaining != null) {
            updateIssueRemaining(issue, newRemaining);
        }

        // 已同步的登记：不反向改日志，正向差额按新同步记录处理（spec：修改登记不反向改日志）
        try {
            syncDeltaOnEdit(db, newHours, issue);
        } catch (Exception e) {
            log.warn("JIRA 工时差额同步 work_log 失败（编辑不受影响）: worklogId={}, err={}",
                    db.getWorklogId(), e.getMessage());
        }
        return rows;
    }

    // ==================== 删除 ====================

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int removeWorklog(Long worklogId) {
        if (worklogId == null) {
            throw new BusinessException("登记ID不能为空");
        }
        JiraWorklog db = requireWorklog(worklogId);
        JiraIssue issue = requireIssue(db.getIssueId());
        projectService.assertIssueWritable(issue.getProjectId());
        // 逻辑删除：汇总不再计入；剩余工时与已同步的 work_log 均不反向改动（spec 未定义回补，保持单向）
        return worklogMapper.deleteById(worklogId);
    }

    // ==================== 查询 ====================

    @Override
    public Map<String, Object> selectIssueWorklogs(Long issueId) {
        JiraIssue issue = requireIssue(issueId);
        projectService.assertProjectVisible(issue.getProjectId());
        List<JiraWorklog> logs = worklogMapper.selectByIssue(issueId);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("issueId", issue.getIssueId());
        data.put("issueNo", issue.getIssueNo());
        data.put("issueTitle", issue.getTitle());
        data.put("estimateHours", issue.getEstimateHours());
        data.put("remainingHours", issue.getRemainingHours());
        data.put("totalHours", worklogMapper.sumHoursByIssue(issueId));
        data.put("logs", logs);
        return data;
    }

    @Override
    public Map<String, Object> selectReport(JiraWorklogQuery query) {
        JiraWorklogQuery q = query == null ? new JiraWorklogQuery() : query;
        if (q.getProjectId() != null) {
            projectService.assertProjectVisible(q.getProjectId());
        }
        List<JiraWorklog> rows = worklogMapper.selectReportList(q,
                SecurityUtils.isSuperAdmin(), SecurityUtils.getUserId());

        // 汇总：总工时 + 按天分布 + 按经办人分布（人员维度按归属 Issue 聚合）
        BigDecimal total = BigDecimal.ZERO;
        Map<String, BigDecimal> byDay = new LinkedHashMap<>();
        Map<String, BigDecimal> byUser = new LinkedHashMap<>();
        for (JiraWorklog row : rows) {
            BigDecimal hours = row.getHoursSpent() == null ? BigDecimal.ZERO : row.getHoursSpent();
            total = total.add(hours);
            String day = row.getWorkDate() == null ? "-" : row.getWorkDate().toString();
            byDay.merge(day, hours, BigDecimal::add);
            String user = StrUtil.blankToDefault(row.getAssigneeName(), "未指派");
            byUser.merge(user, hours, BigDecimal::add);
        }
        List<Map<String, Object>> dayList = new ArrayList<>();
        byDay.entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(e -> {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("workDate", e.getKey());
            item.put("hours", e.getValue());
            dayList.add(item);
        });
        List<Map<String, Object>> userList = new ArrayList<>();
        byUser.entrySet().stream()
                .sorted((a, b) -> b.getValue().compareTo(a.getValue()))
                .forEach(e -> {
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("assigneeName", e.getKey());
                    item.put("hours", e.getValue());
                    userList.add(item);
                });

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("rows", rows);
        data.put("count", rows.size());
        data.put("totalHours", total);
        data.put("byDay", dayList);
        data.put("byUser", userList);
        return data;
    }

    // ==================== 同步开关 ====================

    @Override
    public boolean isSyncEnabled() {
        String value = configService.selectConfigValueByKey(JiraConstants.WORKLOG_SYNC_KEY);
        if (StrUtil.isBlank(value)) {
            return false;
        }
        String v = value.trim().toLowerCase(Locale.ROOT);
        return "true".equals(v) || "1".equals(v) || "on".equals(v) || "yes".equals(v);
    }

    @Override
    public void setSyncEnabled(boolean enabled) {
        String value = Boolean.toString(enabled);
        if (configService.setConfigValue(JiraConstants.WORKLOG_SYNC_KEY, value) == 0) {
            com.aip.platform.system.entity.Config config = new com.aip.platform.system.entity.Config();
            config.setConfigName("JIRA 工时同步工作日志开关");
            config.setConfigKey(JiraConstants.WORKLOG_SYNC_KEY);
            config.setConfigValue(value);
            config.setConfigType(1);
            config.setRemark("开启后 JIRA 登记工时单向生成 work_log；关闭期间产生的登记不回补");
            configService.insertConfig(config);
        }
    }

    // ==================== work 桥接（单向） ====================

    /**
     * 登记即同步（spec：登记即同步场景）：开关开启时落一条 work_log，
     * workDate=登记日期、hoursSpent=耗时、content 含 Issue 编号、userId=登记人、
     * taskId=Issue 桥接的 work_task_id（可空）；回写 synced_work_log_id。
     */
    private void syncOnRegister(JiraWorklog worklog, JiraIssue issue) {
        if (!isSyncEnabled()) {
            return;
        }
        WorkLog workLog = buildWorkLog(issue, worklog.getWorkDate(), worklog.getHoursSpent(),
                "【JIRA " + issue.getIssueNo() + "】" + worklog.getNote());
        int rows = workLogService.insertLog(workLog);
        if (rows > 0 && workLog.getLogId() != null) {
            JiraWorklog syncPatch = new JiraWorklog();
            syncPatch.setWorklogId(worklog.getWorklogId());
            syncPatch.setSyncedWorkLogId(workLog.getLogId());
            syncPatch.setSyncFlag(1);
            worklogMapper.updateById(syncPatch);
            worklog.setSyncedWorkLogId(workLog.getLogId());
            worklog.setSyncFlag(1);
        }
    }

    /**
     * 编辑差额同步（spec：修改登记不反向改日志，变更差额按新登记处理）：
     * 仅对「已同步」的登记生效；正向差额生成一条新的 work_log（不覆盖原日志与
     * synced_work_log_id），负向差额不生成（不反向减少已有日志）。关闭期间产生的
     * 登记（sync_flag=0）编辑后仍不同步（不回补）。
     */
    private void syncDeltaOnEdit(JiraWorklog db, BigDecimal newHours, JiraIssue issue) {
        if (!isSyncEnabled() || db.getSyncFlag() == null || db.getSyncFlag() != 1) {
            return;
        }
        BigDecimal delta = newHours.subtract(db.getHoursSpent());
        if (delta.signum() <= 0) {
            return;
        }
        WorkLog workLog = buildWorkLog(issue, db.getWorkDate(), delta,
                "【JIRA " + issue.getIssueNo() + "】工时调整差额 " + db.getHoursSpent() + "h → " + newHours + "h");
        workLogService.insertLog(workLog);
    }

    /** 组装 work_log（不修改 work 模块任何代码，仅进程内调用既有接口） */
    private WorkLog buildWorkLog(JiraIssue issue, java.time.LocalDate workDate, BigDecimal hours, String content) {
        WorkLog workLog = new WorkLog();
        workLog.setTaskId(issue.getWorkTaskId());
        workLog.setLogTitle("JIRA 工时登记 " + issue.getIssueNo());
        workLog.setContent(content);
        workLog.setWorkDate(workDate);
        workLog.setHoursSpent(hours);
        workLog.setLogType(SYNC_LOG_TYPE);
        workLog.setUserId(SecurityUtils.getUserId());
        workLog.setUsername(SecurityUtils.getUsername());
        return workLog;
    }

    // ==================== 私有辅助 ====================

    /** 剩余工时取值：手动确认/调整优先；否则自动扣减（Issue 未跟踪剩余时留空） */
    private static BigDecimal resolveRemainingAfter(BigDecimal current, BigDecimal hoursSpent, BigDecimal manual) {
        if (manual != null) {
            return clampZero(manual);
        }
        if (current == null) {
            return null;
        }
        return clampZero(current.subtract(hoursSpent));
    }

    private static BigDecimal clampZero(BigDecimal value) {
        return value.signum() <= 0 ? BigDecimal.ZERO : value;
    }

    private void updateIssueRemaining(JiraIssue issue, BigDecimal newRemaining) {
        JiraIssue patch = new JiraIssue();
        patch.setIssueId(issue.getIssueId());
        patch.setRemainingHours(newRemaining);
        issueMapper.updateById(patch);
        issue.setRemainingHours(newRemaining);
    }

    private JiraIssue requireIssue(Long issueId) {
        JiraIssue issue = issueMapper.selectById(issueId);
        if (issue == null) {
            throw new BusinessException("Issue 不存在或已被删除");
        }
        return issue;
    }

    private JiraWorklog requireWorklog(Long worklogId) {
        JiraWorklog worklog = worklogMapper.selectById(worklogId);
        if (worklog == null) {
            throw new BusinessException("工时登记不存在或已被删除");
        }
        return worklog;
    }
}
