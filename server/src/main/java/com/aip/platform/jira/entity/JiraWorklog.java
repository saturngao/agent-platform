package com.aip.platform.jira.entity;

import com.aip.platform.common.BaseEntity;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.format.annotation.DateTimeFormat;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * JIRA 工时登记（design D2 jira_worklog）
 *
 * <p>登记成功后按规则扣减 Issue 剩余工时（remaining_after 留痕）；
 * 同步生成的 work_log 日志 ID 回写 synced_work_log_id（单向桥接，design D8）。</p>
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("jira_worklog")
public class JiraWorklog extends BaseEntity {

    private static final long serialVersionUID = 1L;

    @TableId(value = "worklog_id", type = IdType.AUTO)
    private Long worklogId;

    /** 所属 Issue */
    private Long issueId;

    /** 工作日期 */
    @JsonFormat(pattern = "yyyy-MM-dd")
    @DateTimeFormat(pattern = "yyyy-MM-dd")
    private LocalDate workDate;

    /** 耗时（小时，DECIMAL(6,1)） */
    private BigDecimal hoursSpent;

    /** 登记后剩余工时（登记时 Issue 剩余工时快照，可空=未跟踪剩余） */
    private BigDecimal remainingAfter;

    /** 工作说明 */
    private String note;

    /** 同步生成的 work_log 日志ID（可空=未同步） */
    private Long syncedWorkLogId;

    /** 是否已同步 0 否 1 是 */
    private Integer syncFlag;

    /** 0 正常 2 删除（逻辑删除，不计入汇总） */
    @TableLogic(value = "0", delval = "2")
    private Integer delFlag = 0;

    // ==================== 非数据库字段（联查展示） ====================

    /** Issue 编号 */
    @TableField(exist = false)
    private String issueNo;

    /** Issue 标题 */
    @TableField(exist = false)
    private String issueTitle;

    /** 项目名称 */
    @TableField(exist = false)
    private String projectName;

    /** 所属 Sprint 名称（报表联查） */
    @TableField(exist = false)
    private String sprintName;

    /** Issue 经办人姓名（人员聚合维度） */
    @TableField(exist = false)
    private String assigneeName;

    /** 登记人展示名（联查 sys_user） */
    @TableField(exist = false)
    private String authorName;
}
