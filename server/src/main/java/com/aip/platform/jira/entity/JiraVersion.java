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

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * JIRA 版本（Release）
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("jira_version")
public class JiraVersion extends BaseEntity {

    private static final long serialVersionUID = 1L;

    @TableId(value = "version_id", type = IdType.AUTO)
    private Long versionId;

    /** 项目ID */
    private Long projectId;

    /** 版本名称（项目内唯一） */
    private String name;

    @JsonFormat(pattern = "yyyy-MM-dd")
    @DateTimeFormat(pattern = "yyyy-MM-dd")
    private LocalDate releaseDate;

    /** 版本描述 */
    private String description;

    /** 状态：UNRELEASED / RELEASED / ARCHIVED */
    private String status;

    /** 发布时间 */
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime releasedAt;

    /** 发布说明（Markdown；发布后为只读快照） */
    private String notesMd;

    /** 0 正常 2 删除 */
    @TableLogic(value = "0", delval = "2")
    private Integer delFlag = 0;

    // ==================== 非数据库字段（统计回填） ====================

    /** 修复版本为该版本的 Issue 数 */
    @TableField(exist = false)
    private Integer issueCount;

    /** 其中已完成（状态类别 DONE）数 */
    @TableField(exist = false)
    private Integer doneCount;

    /** 其中未完成数 */
    @TableField(exist = false)
    private Integer openCount;

    /** 影响版本为该版本的 Issue 数 */
    @TableField(exist = false)
    private Integer affectedCount;

    /** 修复版本为该版本的 Issue 列表（详情/发布校验用） */
    @TableField(exist = false)
    private List<JiraIssue> fixIssues;

    /** 按状态类别分组的修复版本统计（detail：total/TODO/DOING/DONE） */
    @TableField(exist = false)
    private Map<String, Object> fixStat;
}
