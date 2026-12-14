package com.aip.platform.jira.entity;

import com.aip.platform.common.BaseEntity;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.format.annotation.DateTimeFormat;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * JIRA Sprint（敏捷迭代）
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("jira_sprint")
public class JiraSprint extends BaseEntity {

    private static final long serialVersionUID = 1L;

    @TableId(value = "sprint_id", type = IdType.AUTO)
    private Long sprintId;

    /** 项目ID */
    private Long projectId;

    /** Sprint 名称 */
    private String name;

    /** Sprint 目标 */
    private String goal;

    @JsonFormat(pattern = "yyyy-MM-dd")
    @DateTimeFormat(pattern = "yyyy-MM-dd")
    private LocalDate startDate;

    @JsonFormat(pattern = "yyyy-MM-dd")
    @DateTimeFormat(pattern = "yyyy-MM-dd")
    private LocalDate endDate;

    /** 状态：PLANNED / ACTIVE / CLOSED */
    private String status;

    /** 关闭时间 */
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime closedAt;

    /** AI 总结（Markdown，任务组 11 生成） */
    private String summaryMd;

    /** 0 正常 2 删除 */
    @TableLogic(value = "0", delval = "2")
    private Integer delFlag = 0;

    // ==================== 非数据库字段（统计回填） ====================

    /** Sprint 内 Issue 数 */
    @com.baomidou.mybatisplus.annotation.TableField(exist = false)
    private Integer issueCount;

    /** 未完成 Issue 数 */
    @com.baomidou.mybatisplus.annotation.TableField(exist = false)
    private Integer openCount;
}
