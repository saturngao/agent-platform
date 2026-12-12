package com.aip.platform.jira.entity;

import com.aip.platform.common.BaseEntity;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * JIRA 自定义字段值（行式 EAV：一个 Issue 一个字段一行，按类型写对应列）
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("jira_field_value")
public class JiraFieldValue extends BaseEntity {

    private static final long serialVersionUID = 1L;

    @TableId(value = "value_id", type = IdType.AUTO)
    private Long valueId;

    /** Issue ID */
    private Long issueId;

    /** 字段ID */
    private Long fieldId;

    /** 文本值（TEXT） */
    private String valText;

    /** 数字值（NUMBER） */
    private BigDecimal valNum;

    /** 日期值（DATE） */
    private LocalDate valDate;

    /** 人员值（USER） */
    private Long valUserId;

    /** 选项值ID（SELECT/MULTI_SELECT，逗号分隔） */
    private String valOptionIds;

    /** 0 正常 2 删除 */
    @TableLogic(value = "0", delval = "2")
    private Integer delFlag = 0;
}
