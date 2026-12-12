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
 * JIRA Issue 状态（项目级，归属状态类别）
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("jira_status")
public class JiraStatus extends BaseEntity {

    private static final long serialVersionUID = 1L;

    @TableId(value = "status_id", type = IdType.AUTO)
    private Long statusId;

    /** 项目ID */
    private Long projectId;

    /** 状态名称 */
    private String name;

    /** 状态类别：TODO / DOING / DONE（报表与看板聚合口径） */
    private String category;

    /** 排序 */
    private Integer sort;

    /** 0 正常 2 删除 */
    @TableLogic(value = "0", delval = "2")
    private Integer delFlag = 0;
}
