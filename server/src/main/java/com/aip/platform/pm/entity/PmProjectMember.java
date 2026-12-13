package com.aip.platform.pm.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * 项目管理-项目成员
 */
@Data
@TableName("pm_project_member")
public class PmProjectMember {

    @TableId(value = "member_id", type = IdType.AUTO)
    private Long memberId;

    private Long projectId;

    private Long userId;

    private String role;

    @TableLogic(value = "0", delval = "2")
    private Integer delFlag;

    private String createBy;

    private String createTime;

    private String updateBy;

    private String updateTime;
}
