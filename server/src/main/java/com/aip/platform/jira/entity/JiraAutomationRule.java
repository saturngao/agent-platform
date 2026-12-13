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
 * JIRA 自动化规则（触发器 + 条件 + 动作）
 *
 * <p>触发器：CREATED/TRANSITIONED/ASSIGNED/COMMENTED；
 * 动作 JSON：SET_FIELD / TRANSITION / NOTIFY / WEBHOOK（以 spec 为准）。</p>
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("jira_automation_rule")
public class JiraAutomationRule extends BaseEntity {

    private static final long serialVersionUID = 1L;

    @TableId(value = "rule_id", type = IdType.AUTO)
    private Long ruleId;

    /** 项目ID */
    private Long projectId;

    /** 规则名称 */
    private String name;

    /** 触发器：CREATED/TRANSITIONED/ASSIGNED/COMMENTED（trigger 为 MySQL 保留字，需转义） */
    @TableField("`trigger`")
    private String trigger;

    /** 触发条件 JSON（如 {"conditions":[{"field":"priority","operator":"=","value":"HIGH"}]}） */
    private String conditionJson;

    /** 动作 JSON：{"action":"TRANSITION","statusId":12} 等 */
    private String actionJson;

    /** 是否启用 0/1 */
    private Integer enabled;

    /** 0 正常 2 删除 */
    @TableLogic(value = "0", delval = "2")
    private Integer delFlag = 0;
}
