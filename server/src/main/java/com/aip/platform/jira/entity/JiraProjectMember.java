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
 * JIRA 项目成员
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("jira_project_member")
public class JiraProjectMember extends BaseEntity {

    private static final long serialVersionUID = 1L;

    @TableId(value = "member_id", type = IdType.AUTO)
    private Long memberId;

    /** 项目ID */
    private Long projectId;

    /** 用户ID */
    private Long userId;

    /** 项目角色：ADMIN / MEMBER / GUEST */
    private String role;

    /** 0 正常 2 删除 */
    @TableLogic(value = "0", delval = "2")
    private Integer delFlag = 0;

    // ==================== 非数据库字段 ====================

    /** 登录账号（左连 sys_user） */
    @TableField(exist = false)
    private String username;

    /** 用户昵称（左连 sys_user） */
    @TableField(exist = false)
    private String nickname;
}
