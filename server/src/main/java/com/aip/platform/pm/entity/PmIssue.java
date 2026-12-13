package com.aip.platform.pm.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * 项目管理-议题
 *
 * <p>显式声明审计字段与逻辑删除字段，不继承 BaseEntity。</p>
 */
@Data
@TableName("pm_issue")
public class PmIssue {

    @TableId(value = "issue_id", type = IdType.AUTO)
    private Long issueId;

    private Long projectId;

    private Long issueNo;

    private String issueKey;

    private String issueType;

    private String summary;

    private String description;

    private Long parentIssueId;

    private Long sprintId;

    private String status;

    private String priority;

    private String severity;

    private Long assigneeId;

    private Long reporterId;

    private Integer backlogOrder;

    @TableLogic(value = "0", delval = "2")
    private Integer delFlag;

    private String createBy;

    private String createTime;

    private String updateBy;

    private String updateTime;
}
