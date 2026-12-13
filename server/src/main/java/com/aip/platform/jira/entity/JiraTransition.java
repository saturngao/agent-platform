package com.aip.platform.jira.entity;

import com.aip.platform.common.BaseEntity;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.util.List;

/**
 * JIRA 状态转迁规则（design D5 第一层：事实状态机）
 *
 * <p>定义「起始状态 → 目标状态」的名称、允许角色、条件表达式与必填字段；
 * 转迁成功后可异步触发 {@code workflow_def_id} 指向的工作流定义（第二层流程编排）。</p>
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("jira_transition")
public class JiraTransition extends BaseEntity {

    private static final long serialVersionUID = 1L;

    @TableId(value = "transition_id", type = IdType.AUTO)
    private Long transitionId;

    /** 项目ID */
    private Long projectId;

    /** 起始状态ID */
    private Long fromStatusId;

    /** 目标状态ID */
    private Long toStatusId;

    /** 转迁名称（如 开始处理 / 完成） */
    private String name;

    /** 允许执行的项目角色（逗号分隔，空=不限） */
    private String allowedRoles;

    /** 条件表达式（白名单字段 + 有限运算符，纯 Java 解析） */
    private String conditionExpr;

    /** 必填字段 JSON 数组，如 ["assignee_id","priority"] */
    private String requiredFields;

    /** 转迁成功后异步触发的工作流定义ID（可空） */
    private Long workflowDefId;

    /** 排序 */
    private Integer sort;

    /** 0 正常 2 删除 */
    @TableLogic(value = "0", delval = "2")
    private Integer delFlag = 0;

    // ==================== 非数据库字段（展示回填） ====================

    /** 起始状态名称 */
    @TableField(exist = false)
    private String fromStatusName;

    /** 目标状态名称 */
    @TableField(exist = false)
    private String toStatusName;

    /** 目标状态类别 */
    @TableField(exist = false)
    private String toStatusCategory;

    /** 必填字段键列表（解析自 requiredFields JSON） */
    @TableField(exist = false)
    private List<String> requiredFieldList;
}
