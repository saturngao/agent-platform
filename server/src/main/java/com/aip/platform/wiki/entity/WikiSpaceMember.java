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
 * Wiki 空间成员
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("wiki_space_member")
public class WikiSpaceMember extends BaseEntity {

    private static final long serialVersionUID = 1L;

    @TableId(value = "member_id", type = IdType.AUTO)
    private Long memberId;

    /** 空间ID */
    private Long spaceId;

    /** 用户ID */
    private Long userId;

    /** 空间角色：ADMIN / MEMBER / GUEST */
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
