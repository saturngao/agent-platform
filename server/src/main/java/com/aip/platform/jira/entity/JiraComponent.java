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
 * JIRA 组件（项目模块，可设默认经办人）
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("jira_component")
public class JiraComponent extends BaseEntity {

    private static final long serialVersionUID = 1L;

    @TableId(value = "component_id", type = IdType.AUTO)
    private Long componentId;

    /** 项目ID */
    private Long projectId;

    /** 组件名称 */
    private String name;

    /** 组件描述 */
    private String description;

    /** 默认经办人ID（创建 Issue 未指定经办人时使用） */
    private Long defaultAssigneeId;

    /** 0 正常 2 删除 */
    @TableLogic(value = "0", delval = "2")
    private Integer delFlag = 0;

    // ==================== 非数据库字段 ====================

    /** 默认经办人姓名（展示用） */
    @TableField(exist = false)
    private String defaultAssigneeName;
}
