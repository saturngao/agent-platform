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
 * JIRA Issue 评论
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("jira_comment")
public class JiraComment extends BaseEntity {

    private static final long serialVersionUID = 1L;

    @TableId(value = "comment_id", type = IdType.AUTO)
    private Long commentId;

    /** 所属 Issue */
    private Long issueId;

    /** 评论内容（Markdown 原文，前端渲染，禁执行脚本） */
    private String content;

    /** 提及的用户 ID（逗号分隔，保存时由后端解析 @用户名 得到） */
    private String mentions;

    /** 是否编辑过：0 否 1 是（前端显示"已编辑"） */
    private Integer editedFlag;

    /** 0 正常 2 删除（逻辑删除，列表不再展示） */
    @TableLogic(value = "0", delval = "2")
    private Integer delFlag = 0;

    // ==================== 非数据库字段 ====================

    /** 作者展示名（联查 sys_user 昵称兜底用户名） */
    @TableField(exist = false)
    private String authorName;

    /** 提及用户的展示名（逗号分隔，前端高亮用） */
    @TableField(exist = false)
    private String mentionNames;
}
