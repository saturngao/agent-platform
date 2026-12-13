package com.aip.platform.pm.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * 项目管理-项目
 *
 * <p>显式声明审计字段，不继承 BaseEntity，避免引入表中不存在的 remark / params 列。</p>
 */
@Data
@TableName("pm_project")
public class PmProject {

    @TableId(value = "project_id", type = IdType.AUTO)
    private Long projectId;

    private String projectKey;

    private String projectName;

    private String description;

    private Long leadUserId;

    private Long issueSeq;

    private String status;

    @TableLogic(value = "0", delval = "2")
    private Integer delFlag;

    private String createBy;

    private String createTime;

    private String updateBy;

    private String updateTime;
}
