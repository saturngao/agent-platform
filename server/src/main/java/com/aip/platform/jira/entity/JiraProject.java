package com.aip.platform.jira.entity;

import com.aip.platform.common.BaseEntity;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * JIRA 项目
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("jira_project")
public class JiraProject extends BaseEntity {

    private static final long serialVersionUID = 1L;

    @TableId(value = "project_id", type = IdType.AUTO)
    private Long projectId;

    /** 项目键（全局唯一，字母数字 2-10，统一大写存储） */
    private String projectKey;

    /** 项目名称 */
    private String name;

    /** 项目类型：SOFTWARE / BUSINESS / GENERAL */
    private String type;

    /** 项目描述 */
    private String description;

    /** 项目负责人ID */
    private Long ownerId;

    /** 负责人姓名（冗余） */
    private String ownerName;

    /** 状态：ENABLED / DISABLED / ARCHIVED（归档后只读） */
    private String status;

    /** Issue 编号当前序号（原子递增） */
    private Long issueSeq;

    /** 0 正常 2 删除 */
    @TableLogic(value = "0", delval = "2")
    private Integer delFlag = 0;

    // ==================== 非数据库字段 ====================

    /** 成员数（子查询统计） */
    @TableField(exist = false)
    private Integer memberCount;

    /** Issue 总数（统计用） */
    @TableField(exist = false)
    private Integer issueCount;
}
