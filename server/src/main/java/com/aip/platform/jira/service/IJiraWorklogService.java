package com.aip.platform.jira.service;

import com.aip.platform.jira.entity.JiraWorklog;
import com.aip.platform.jira.vo.JiraWorklogQuery;

import java.util.Map;

/**
 * JIRA 工时业务接口（任务组 9：工时与 work 桥接）
 */
public interface IJiraWorklogService {

    /**
     * Issue 工时登记：扣减剩余工时（默认自动减去本次耗时，下限 0，remaining_after 留痕），
     * 同步开关开启时单向落一条 work_log 并回写 synced_work_log_id
     *
     * @param worklog body：issueId、workDate、hoursSpent、note 必填；remainingAfter 可选（手动确认/调整）
     * @return 登记结果（含回写后的同步信息）
     */
    JiraWorklog addWorklog(JiraWorklog worklog);

    /**
     * 编辑登记：重算差额（撤销旧值影响再应用新值，下限 0）；
     * 已同步的登记不反向改日志，正向差额按新同步记录处理
     *
     * @param worklog body：worklogId、workDate、hoursSpent、note；remainingAfter 可选
     * @return 影响行数
     */
    int editWorklog(JiraWorklog worklog);

    /**
     * 删除登记（逻辑删除，不计入汇总；已同步的日志不反向改动）
     *
     * @param worklogId 登记ID
     * @return 影响行数
     */
    int removeWorklog(Long worklogId);

    /**
     * 某 Issue 的工时列表与汇总（总工时、预估/剩余并列展示）
     *
     * @param issueId Issue ID
     * @return {issueNo, issueTitle, estimateHours, remainingHours, totalHours, logs: [...]}
     */
    Map<String, Object> selectIssueWorklogs(Long issueId);

    /**
     * 工时报表：按项目/Sprint/人员/日期范围输出登记明细与汇总
     *
     * @param query 过滤条件
     * @return {rows, totalHours, byDay: [{workDate, hours}], byUser: [{assigneeName, hours}]}
     */
    Map<String, Object> selectReport(JiraWorklogQuery query);

    /**
     * 工时同步开关状态（系统参数 jira.worklog.sync，默认关）
     */
    boolean isSyncEnabled();

    /**
     * 设置工时同步开关（写入系统参数）
     *
     * @param enabled 是否开启
     */
    void setSyncEnabled(boolean enabled);
}
