package com.aip.platform.jira.mapper;

import com.aip.platform.jira.entity.JiraField;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/**
 * JIRA 自定义字段数据访问
 */
public interface JiraFieldMapper extends BaseMapper<JiraField> {

    /**
     * 字段键重复检查（排除自身，逻辑删除不计）
     */
    @Select("SELECT COUNT(1) FROM jira_field WHERE field_key = #{fieldKey} "
            + "AND del_flag = 0 AND (#{excludeId} IS NULL OR field_id != #{excludeId})")
    int countByKey(@Param("fieldKey") String fieldKey, @Param("excludeId") Long excludeId);

    /**
     * 按字段键查行（含已逻辑删除的行，键复活用）
     */
    @Select("SELECT * FROM jira_field WHERE field_key = #{fieldKey} LIMIT 1")
    JiraField selectAnyByKey(@Param("fieldKey") String fieldKey);

    /**
     * 复活逻辑删除的字段行并重置定义（uk_field_key 与逻辑删除共存，重插会撞唯一键）
     */
    @Update("UPDATE jira_field SET name = #{name}, field_type = #{fieldType}, "
            + "description = #{description}, enabled = #{enabled}, del_flag = 0 "
            + "WHERE field_id = #{fieldId}")
    int resurrect(@Param("fieldId") Long fieldId, @Param("name") String name,
                  @Param("fieldType") String fieldType, @Param("description") String description,
                  @Param("enabled") Integer enabled);

    /**
     * 统计引用某选项的 Issue 数量（逗号分隔列表的边界精确匹配，兼容 MySQL/MariaDB 与 H2）
     */
    @Select("SELECT COUNT(1) FROM jira_field_value "
            + "WHERE CONCAT(',', val_option_ids, ',') LIKE CONCAT('%,', #{optionId}, ',%') "
            + "AND del_flag = 0")
    int countValuesByOption(@Param("optionId") Long optionId);
}
