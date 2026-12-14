package com.aip.platform.jira.entity;

import com.aip.platform.common.BaseEntity;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * JIRA 自定义字段选项（单选/多选字段的候选取值）
 *
 * <p>project_id 为 NULL 表示全局选项；指定项目则仅在该项目上下文展示，
 * 实现同一字段在不同项目拥有不同选项集。</p>
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("jira_field_option")
public class JiraFieldOption extends BaseEntity {

    private static final long serialVersionUID = 1L;

    @TableId(value = "option_id", type = IdType.AUTO)
    private Long optionId;

    /** 字段ID */
    private Long fieldId;

    /** 项目ID（NULL=全局选项） */
    private Long projectId;

    /** 选项值 */
    private String value;

    /** 排序（按提交顺序） */
    private Integer sort;

    /** 0 正常 2 删除 */
    @TableLogic(value = "0", delval = "2")
    private Integer delFlag = 0;
}
