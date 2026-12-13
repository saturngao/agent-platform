package com.aip.platform.pm.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;

/**
 * 项目管理-Sprint
 */
@Data
@TableName("pm_sprint")
public class PmSprint {

    @TableId(value = "sprint_id", type = IdType.AUTO)
    private Long sprintId;

    private Long projectId;

    private String sprintName;

    private LocalDate startDate;

    private LocalDate endDate;

    private String status;

    @TableLogic(value = "0", delval = "2")
    private Integer delFlag;

    private String createBy;

    private String createTime;

    private String updateBy;

    private String updateTime;
}
