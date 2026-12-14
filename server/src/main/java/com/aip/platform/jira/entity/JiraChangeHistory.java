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
 * JIRA Issue 变更历史（字段级留痕）
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("jira_change_history")
public class JiraChangeHistory extends BaseEntity {

    private static final long serialVersionUID = 1L;

    @TableId(value = "history_id", type = IdType.AUTO)
    private Long historyId;

    /** Issue ID */
    private Long issueId;

    /** 字段名（status/assignee/priority/title/description/labels/component/epic/sprint/版本/自定义字段名） */
    private String fieldName;

    /** 旧值（展示值） */
    private String oldValue;

    /** 新值（展示值） */
    private String newValue;

    /** 操作人 */
    private String operator;

    /** 来源：LIST/BOARD/BULK/AUTOMATION/IMPORT */
    private String source;

    /** 0 正常 2 删除 */
    @TableLogic(value = "0", delval = "2")
    private Integer delFlag = 0;

    // ==================== 非数据库字段（展示回填） ====================

    /** 来源中文标签（前端展示） */
    @TableField(exist = false)
    private String sourceLabel;
}
