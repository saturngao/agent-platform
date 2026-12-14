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
 * JIRA 看板（Scrum / Kanban）
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("jira_board")
public class JiraBoard extends BaseEntity {

    private static final long serialVersionUID = 1L;

    @TableId(value = "board_id", type = IdType.AUTO)
    private Long boardId;

    /** 项目ID */
    private Long projectId;

    /** 看板名称 */
    private String name;

    /** 看板类型：SCRUM / KANBAN */
    private String type;

    /** 泳道方式：NONE / ASSIGNEE / EPIC / PRIORITY / TYPE */
    private String swimlane;

    /** 0 正常 2 删除 */
    @TableLogic(value = "0", delval = "2")
    private Integer delFlag = 0;

    // ==================== 非数据库字段 ====================

    /** 看板列（查询回填） */
    @TableField(exist = false)
    private java.util.List<JiraBoardColumn> columns;
}
