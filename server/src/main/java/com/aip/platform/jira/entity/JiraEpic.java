package com.aip.platform.jira.entity;

import com.aip.platform.common.BaseEntity;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * JIRA Epic（史诗）
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("jira_epic")
public class JiraEpic extends BaseEntity {

    private static final long serialVersionUID = 1L;

    @TableId(value = "epic_id", type = IdType.AUTO)
    private Long epicId;

    /** 项目ID */
    private Long projectId;

    /** Epic 名称 */
    private String name;

    /** 颜色 */
    private String color;

    /** 状态：OPEN / CLOSED */
    private String status;

    /** 是否完成 0/1 */
    private Integer done;

    /** 0 正常 2 删除 */
    @TableLogic(value = "0", delval = "2")
    private Integer delFlag = 0;
}
