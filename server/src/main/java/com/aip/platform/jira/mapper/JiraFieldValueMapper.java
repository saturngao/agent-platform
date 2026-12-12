package com.aip.platform.jira.mapper;

import com.aip.platform.jira.entity.JiraFieldValue;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

/**
 * JIRA 自定义字段值数据访问
 *
 * <p>值行按 (issue_id, field_id) 唯一，逻辑删除后重设值需要「复活」原行，
 * 因此 upsert 相关语句不拼接 del_flag 过滤。</p>
 */
public interface JiraFieldValueMapper extends BaseMapper<JiraFieldValue> {

    /**
     * 查询 Issue 的有效字段值（del_flag=0）
     */
    @Select("SELECT * FROM jira_field_value WHERE issue_id = #{issueId} AND del_flag = 0")
    List<JiraFieldValue> selectByIssue(@Param("issueId") Long issueId);

    /**
     * 查询某字段在某 Issue 上的值行（含已逻辑删除的行，upsert 定位用）
     */
    @Select("SELECT * FROM jira_field_value WHERE issue_id = #{issueId} AND field_id = #{fieldId} LIMIT 1")
    JiraFieldValue selectAny(@Param("issueId") Long issueId, @Param("fieldId") Long fieldId);

    /**
     * 按值行覆盖更新（含复活逻辑删除行）；不存在的行由 BaseMapper.insert 插入
     */
    @Update("UPDATE jira_field_value SET val_text = #{v.valText}, val_num = #{v.valNum}, "
            + "val_date = #{v.valDate}, val_user_id = #{v.valUserId}, val_option_ids = #{v.valOptionIds}, "
            + "del_flag = 0 WHERE issue_id = #{v.issueId} AND field_id = #{v.fieldId}")
    int upsert(@Param("v") JiraFieldValue v);
}
