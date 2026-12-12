package com.aip.platform.jira.service;

import com.aip.platform.jira.entity.JiraField;
import com.aip.platform.jira.entity.JiraFieldBinding;
import com.aip.platform.jira.entity.JiraFieldOption;
import com.aip.platform.jira.vo.JiraFieldValueVO;

import java.util.List;

/**
 * JIRA 自定义字段服务
 */
public interface IJiraFieldService {

    /** 字段列表（含选项与类型绑定，设置页用；projectId 仅过滤绑定展示） */
    List<JiraField> selectFields(Long projectId);

    /** 创建字段（键全局唯一、类型不可变、选项按提交顺序保存） */
    JiraField insertField(JiraField field);

    /** 更新字段（仅名称/说明/启停；键与类型不可修改） */
    int updateField(JiraField field);

    /** 批量删除字段（级联逻辑删除选项、绑定与全部值） */
    int deleteFields(List<Long> ids);

    /** 新增选项（SELECT/MULTI_SELECT 字段） */
    JiraFieldOption insertOption(JiraFieldOption option);

    /** 修改选项值（值文本可改，ID 不变，引用不受影响） */
    int updateOption(JiraFieldOption option);

    /** 删除选项（被 Issue 引用时拒绝并提示受影响数量） */
    int deleteOption(Long optionId);

    /** 保存字段在某项目的全部类型绑定（整组替换） */
    int saveBindings(Long fieldId, Long projectId, List<JiraFieldBinding> bindings);

    /** Issue 表单字段（按项目+Issue 类型过滤启用字段，含必填/默认值/选项） */
    List<JiraFieldValueVO> formFields(Long projectId, Long issueTypeId);

    /** 保存 Issue 的自定义字段值（必填校验、默认值、六类型校验、按绑定过滤） */
    void saveIssueValues(Long issueId, Long projectId, Long issueTypeId, List<JiraFieldValueVO> values);

    /** Issue 详情字段值回显（含停用字段的历史值，含展示值解析） */
    List<JiraFieldValueVO> resolveIssueValues(Long issueId);
}
