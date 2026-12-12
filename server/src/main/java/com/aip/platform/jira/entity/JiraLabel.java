package com.aip.platform.jira.entity;

import com.aip.platform.common.BaseEntity;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * JIRA 标签（项目内名称唯一）
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("jira_label")
public class JiraLabel extends BaseEntity {

    private static final long serialVersionUID = 1L;

    @TableId(value = "label_id", type = IdType.AUTO)
    private Long labelId;

    /** 项目ID */
    private Long projectId;

    /** 标签名称（项目内唯一） */
    private String name;

    /** 颜色 */
    private String color;

    /** 0 正常 2 删除 */
    @TableLogic(value = "0", delval = "2")
    private Integer delFlag = 0;
}
