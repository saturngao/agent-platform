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
 * JIRA 看板列（与 Issue 状态一一映射，含 WIP 上限）
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("jira_board_column")
public class JiraBoardColumn extends BaseEntity {

    private static final long serialVersionUID = 1L;

    @TableId(value = "column_id", type = IdType.AUTO)
    private Long columnId;

    /** 看板ID */
    private Long boardId;

    /** 映射的 Issue 状态ID */
    private Long statusId;

    /** 列名（默认取状态名） */
    private String name;

    /** WIP 数量上限（null = 不限） */
    private Integer wipLimit;

    /** 排序 */
    private Integer sort;

    /** 0 正常 2 删除 */
    @TableLogic(value = "0", delval = "2")
    private Integer delFlag = 0;

    // ==================== 非数据库字段（聚合数据回填） ====================

    /** 状态名（回填） */
    @TableField(exist = false)
    private String statusName;

    /** 状态类别（回填）：TODO/DOING/DONE */
    @TableField(exist = false)
    private String statusCategory;

    /** 列内卡片数（聚合回填） */
    @TableField(exist = false)
    private Integer cardCount;

    /** 是否超 WIP 上限（聚合回填；spec：允许放置但高亮告警） */
    @TableField(exist = false)
    private Boolean overWip;
}
