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
import java.time.LocalDateTime;
import java.util.List;

/**
 * JIRA Issue
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("jira_issue")
public class JiraIssue extends BaseEntity {

    private static final long serialVersionUID = 1L;

    @TableId(value = "issue_id", type = IdType.AUTO)
    private Long issueId;

    /** Issue 编号（KEY-n，全局唯一） */
    private String issueNo;

    /** 项目ID */
    private Long projectId;

    /** Issue 类型ID */
    private Long issueTypeId;

    /** 状态ID */
    private Long statusId;

    /** 标题（1-200） */
    private String title;

    /** Markdown 描述 */
    private String description;

    /** 所属 Epic */
    private Long epicId;

    /** 父 Issue ID（子任务用，0 或 null 为顶级） */
    private Long parentId;

    /** 经办人ID */
    private Long assigneeId;

    /** 经办人姓名（冗余） */
    private String assigneeName;

    /** 报告人ID */
    private Long reporterId;

    /** 优先级：HIGHEST / HIGH / MEDIUM / LOW / LOWEST */
    private String priority;

    /** 标签ID（逗号分隔） */
    private String labelIds;

    /** 组件ID */
    private Long componentId;

    /** 所属 Sprint */
    private Long sprintId;

    /** 修复版本ID（逗号分隔） */
    private String fixVersionIds;

    /** 影响版本ID（逗号分隔） */
    private String affectedVersionIds;

    /** 预估工时（小时） */
    private BigDecimal estimateHours;

    /** 剩余工时（小时） */
    private BigDecimal remainingHours;

    @JsonFormat(pattern = "yyyy-MM-dd")
    @DateTimeFormat(pattern = "yyyy-MM-dd")
    private LocalDate startDate;

    @JsonFormat(pattern = "yyyy-MM-dd")
    @DateTimeFormat(pattern = "yyyy-MM-dd")
    private LocalDate dueDate;

    /** 完成时间 */
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime finishTime;

    /** Backlog 排序键（中值插入，间距不足时整段重整） */
    private Double backlogRank;

    /** Sprint/看板内排序键 */
    private Double sprintRank;

    /** 桥接的 work_task ID（可空，单关联） */
    private Long workTaskId;

    /** 0 正常 2 删除 */
    @TableLogic(value = "0", delval = "2")
    private Integer delFlag = 0;

    // ==================== 非数据库字段（展示，由 Mapper 联查回填） ====================

    /** 项目名称 */
    @TableField(exist = false)
    private String projectName;

    /** 类型名称 */
    @TableField(exist = false)
    private String typeName;

    /** 状态名称 */
    @TableField(exist = false)
    private String statusName;

    /** 状态类别（TODO/DOING/DONE） */
    @TableField(exist = false)
    private String statusCategory;

    /** Epic 名称 */
    @TableField(exist = false)
    private String epicName;

    /** 组件名称 */
    @TableField(exist = false)
    private String componentName;

    /** 报告人姓名 */
    @TableField(exist = false)
    private String reporterName;

    /** 逾期标记（路线图：截止日期已过且未完成，服务端计算回填） */
    @TableField(exist = false)
    private Boolean overdue;

    /** 关联工作任务标题（work-integration：详情摘要展示） */
    @TableField(exist = false)
    private String workTaskTitle;

    /** 关联工作任务状态 */
    @TableField(exist = false)
    private String workTaskStatus;

    /** 关联工作任务负责人 */
    @TableField(exist = false)
    private String workTaskAssignee;

    /** 关联工作任务进度（0~100） */
    @TableField(exist = false)
    private Integer workTaskProgress;

    /** 标签名称（逗号分隔，Service 回填） */
    @TableField(exist = false)
    private String labelNames;

    /** 子任务（详情用） */
    @TableField(exist = false)
    private List<JiraIssue> children;

    /** 自定义字段值（提交入参；详情回显时为解析后的列表） */
    @TableField(exist = false)
    private List<com.aip.platform.jira.vo.JiraFieldValueVO> fieldValues;

    /** Issue 关联（详情双向展示：发起 + 被指向，Service 回填） */
    @TableField(exist = false)
    private List<com.aip.platform.jira.vo.JiraIssueLinkVO> links;

    // ==================== 非数据库字段（更新链路元数据） ====================

    /**
     * 变更来源（不落库，仅传给更新链路做历史留痕与自动化触发控制）：
     * LIST / BOARD / BULK / AUTOMATION / IMPORT；缺省按 LIST 处理。
     */
    @TableField(exist = false)
    private String changeSource;

    // ==================== 非数据库字段（查询条件） ====================

    /** 查询条件：仅 Backlog（sprint_id IS NULL） */
    @TableField(exist = false)
    private Boolean inBacklog;

    /** 查询条件：创建时间起始（yyyy-MM-dd） */
    @TableField(exist = false)
    private String beginTime;

    /** 查询条件：创建时间结束（yyyy-MM-dd） */
    @TableField(exist = false)
    private String endTime;
}
