package com.aip.platform.jira.vo;

import com.aip.platform.jira.entity.JiraFieldOption;
import lombok.Data;

import java.util.List;

/**
 * 自定义字段值 VO（表单字段/表单提交入参 / 详情回显出参）
 *
 * <p>入参：fieldId + value（统一字符串；多选为逗号分隔的选项ID）。
 * 出参：表单接口回填 fieldKey/name/fieldType/required/defaultValue/options；
 * 详情接口回填 fieldKey/name/fieldType/value/display。</p>
 */
@Data
public class JiraFieldValueVO {

    /** 字段ID */
    private Long fieldId;

    /** 原始值（多选为逗号分隔选项ID） */
    private String value;

    // ==================== 表单字段接口回填 ====================

    /** 字段键 */
    private String fieldKey;

    /** 字段名称 */
    private String name;

    /** 字段类型：TEXT / NUMBER / DATE / SELECT / MULTI_SELECT / USER */
    private String fieldType;

    /** 是否必填（绑定定义） */
    private Boolean required;

    /** 默认值（绑定定义，已按类型归一化） */
    private String defaultValue;

    /** 候选选项（SELECT/MULTI_SELECT，项目上下文过滤后） */
    private List<JiraFieldOption> options;

    // ==================== 详情回显回填 ====================

    /** 展示值（选项名/用户昵称/格式化日期） */
    private String display;
}
