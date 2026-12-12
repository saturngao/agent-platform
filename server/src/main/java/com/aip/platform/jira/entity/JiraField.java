package com.aip.platform.jira.entity;

import com.aip.platform.common.BaseEntity;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.util.List;

/**
 * JIRA 自定义字段定义
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("jira_field")
public class JiraField extends BaseEntity {

    private static final long serialVersionUID = 1L;

    @TableId(value = "field_id", type = IdType.AUTO)
    private Long fieldId;

    /** 字段键（全局唯一，创建后不可修改） */
    private String fieldKey;

    /** 字段名称 */
    private String name;

    /** 类型：TEXT / NUMBER / DATE / SELECT / MULTI_SELECT / USER（创建后不可修改） */
    private String fieldType;

    /** 说明 */
    private String description;

    /** 是否启用：1 启用 0 停用（停用后不出现在表单/筛选，历史值保留） */
    private Integer enabled;

    /** 0 正常 2 删除 */
    @TableLogic(value = "0", delval = "2")
    private Integer delFlag = 0;

    // ==================== 非数据库字段 ====================

    /** 选项（SELECT/MULTI_SELECT，按提交顺序保存） */
    @TableField(exist = false)
    private List<JiraFieldOption> options;

    /** 类型绑定（字段上下文） */
    @TableField(exist = false)
    private List<JiraFieldBinding> bindings;
}
