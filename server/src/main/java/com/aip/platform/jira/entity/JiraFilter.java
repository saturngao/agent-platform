package com.aip.platform.jira.entity;

import com.aip.platform.common.BaseEntity;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * JIRA 保存的筛选器
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("jira_filter")
public class JiraFilter extends BaseEntity {

    private static final long serialVersionUID = 1L;

    @TableId(value = "filter_id", type = IdType.AUTO)
    private Long filterId;

    /** 筛选器名称 */
    private String name;

    /** JQL 语句 */
    private String jql;

    /** 是否共享：1 共享（全部用户可见可用） 0 个人（仅创建者可见） */
    private Integer shared;

    /** 0 正常 2 删除 */
    @TableLogic(value = "0", delval = "2")
    private Integer delFlag = 0;
}
