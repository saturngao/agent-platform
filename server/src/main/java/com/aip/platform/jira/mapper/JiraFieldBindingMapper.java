package com.aip.platform.jira.mapper;

import com.aip.platform.jira.entity.JiraFieldBinding;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

/**
 * JIRA 自定义字段类型绑定数据访问
 *
 * <p>{@code uk_binding(field_id, project_id, issue_type_id)} 与逻辑删除共存：
 * 重插绑定会撞唯一键，因此替换语义通过「复活更新已有行 + 逻辑删除多余行」实现，
 * 相关语句不拼接 del_flag 过滤。</p>
 */
public interface JiraFieldBindingMapper extends BaseMapper<JiraFieldBinding> {

    /**
     * 查询字段在某项目的全部绑定行（含已逻辑删除的行，替换/复活用）
     */
    @Select("SELECT * FROM jira_field_binding WHERE field_id = #{fieldId} AND project_id = #{projectId}")
    List<JiraFieldBinding> selectAnyList(@Param("fieldId") Long fieldId, @Param("projectId") Long projectId);

    /**
     * 查询字段在某项目某类型上的绑定行（含已逻辑删除的行）
     */
    @Select("SELECT * FROM jira_field_binding WHERE field_id = #{fieldId} "
            + "AND project_id = #{projectId} AND issue_type_id = #{issueTypeId} LIMIT 1")
    JiraFieldBinding selectAny(@Param("fieldId") Long fieldId, @Param("projectId") Long projectId,
                               @Param("issueTypeId") Long issueTypeId);

    /**
     * 复活/覆盖更新绑定行（含复活逻辑删除行）
     */
    @Update("UPDATE jira_field_binding SET required = #{b.required}, "
            + "default_value = #{b.defaultValue}, del_flag = 0 "
            + "WHERE binding_id = #{b.bindingId}")
    int resurrect(@Param("b") JiraFieldBinding b);
}
