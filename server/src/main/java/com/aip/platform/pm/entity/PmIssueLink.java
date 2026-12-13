package com.aip.platform.pm.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * 项目管理-议题关联
 */
@Data
@TableName("pm_issue_link")
public class PmIssueLink {

    @TableId(value = "link_id", type = IdType.AUTO)
    private Long linkId;

    private Long projectId;

    private Long fromIssueId;

    private Long toIssueId;

    private String linkType;

    @TableLogic(value = "0", delval = "2")
    private Integer delFlag;

    private String createBy;

    private String createTime;

    private String updateBy;

    private String updateTime;
}
