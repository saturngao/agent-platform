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
 * JIRA Issue 类型（项目级）
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("jira_issue_type")
public class JiraIssueType extends BaseEntity {

    private static final long serialVersionUID = 1L;

    @TableId(value = "type_id", type = IdType.AUTO)
    private Long typeId;

    /** 项目ID */
    private Long projectId;

    /** 类型名称（默认预置：史诗/故事/任务/缺陷） */
    private String name;

    /** 图标 */
    private String icon;

    /** 颜色 */
    private String color;

    /** 是否允许子任务 0/1 */
    private Integer enableSubtask;

    /** 是否启用 0/1（停用后不可用于新建，既有 Issue 不受影响） */
    private Integer enabled;

    /** 排序 */
    private Integer sort;

    /** 0 正常 2 删除 */
    @TableLogic(value = "0", delval = "2")
    private Integer delFlag = 0;
}
