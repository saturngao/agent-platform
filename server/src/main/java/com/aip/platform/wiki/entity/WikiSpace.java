package com.aip.platform.wiki.entity;

import com.aip.platform.common.BaseEntity;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * Wiki 知识空间
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("wiki_space")
public class WikiSpace extends BaseEntity {

    private static final long serialVersionUID = 1L;

    @TableId(value = "space_id", type = IdType.AUTO)
    private Long spaceId;

    /** 空间键（全局唯一，字母数字 2-16，统一大写存储） */
    private String spaceKey;

    /** 空间名称 */
    private String name;

    /** 空间描述 */
    private String description;

    /** 图标 */
    private String icon;

    /** 可见性：PUBLIC（全员可读、成员可写）/ PRIVATE（仅成员） */
    private String visibility;

    /** 关联的 JIRA 项目 ID（可选；一个 JIRA 项目至多被一个空间关联） */
    private Long jiraProjectId;

    /** 0 正常 2 删除 */
    @TableLogic(value = "0", delval = "2")
    private Integer delFlag = 0;

    // ==================== 非数据库字段 ====================

    /** 成员数（子查询统计） */
    @TableField(exist = false)
    private Integer memberCount;

    /** 页面数（统计用） */
    @TableField(exist = false)
    private Integer pageCount;

    /** 关联 JIRA 项目键（联查 jira_project，项目删除后为空） */
    @TableField(exist = false)
    private String jiraProjectKey;

    /** 关联 JIRA 项目名称（联查，项目删除后为空） */
    @TableField(exist = false)
    private String jiraProjectName;

    /** 当前用户在该空间的角色（PUBLIC 非成员时为 null） */
    @TableField(exist = false)
    private String myRole;
}
