package com.aip.platform.jira.entity;

import com.aip.platform.common.BaseEntity;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * JIRA 自定义字段与 Issue 类型的绑定（字段上下文）
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("jira_field_binding")
public class JiraFieldBinding extends BaseEntity {

    private static final long serialVersionUID = 1L;

    @TableId(value = "binding_id", type = IdType.AUTO)
    private Long bindingId;

    /** 字段ID */
    private Long fieldId;

    /** 项目ID */
    private Long projectId;

    /** Issue 类型ID */
    private Long issueTypeId;

    /** 是否必填 0/1 */
    private Integer required;

    /** 默认值（文本原样；选项/人员为 ID；多选为逗号分隔） */
    private String defaultValue;

    /** 0 正常 2 删除 */
    @TableLogic(value = "0", delval = "2")
    private Integer delFlag = 0;
}
