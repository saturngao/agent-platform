package com.aip.platform.jira.mapper;

import com.aip.platform.jira.entity.JiraVersion;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * JIRA 版本数据访问
 *
 * <p>Issue 与版本为逗号列关联（fix_version_ids / affected_version_ids），
 * 匹配统一用 {@code CONCAT(',', col, ',') LIKE CONCAT('%,', version_id, ',%')}
 * 边界匹配（H2 与 MySQL 双兼容，无 FIND_IN_SET）。</p>
 */
public interface JiraVersionMapper extends BaseMapper<JiraVersion> {

    /** 版本聚合统计子查询（实时查询不落中间表） */
    String VERSION_COUNTS =
            "(SELECT COUNT(1) FROM jira_issue i WHERE i.del_flag = 0"
                    + " AND CONCAT(',', i.fix_version_ids, ',') LIKE CONCAT('%,', v.version_id, ',%')) AS issue_count, "
            + "(SELECT COUNT(1) FROM jira_issue i JOIN jira_status s ON i.status_id = s.status_id"
                    + " WHERE i.del_flag = 0 AND s.category = 'DONE'"
                    + " AND CONCAT(',', i.fix_version_ids, ',') LIKE CONCAT('%,', v.version_id, ',%')) AS done_count, "
            + "(SELECT COUNT(1) FROM jira_issue i WHERE i.del_flag = 0"
                    + " AND CONCAT(',', i.affected_version_ids, ',') LIKE CONCAT('%,', v.version_id, ',%')) AS affected_count ";

    /**
     * 项目版本列表（新 → 旧，含修复/影响版本聚合统计；归档默认隐藏）
     */
    @Select("<script>SELECT v.*, " + VERSION_COUNTS
            + "FROM jira_version v WHERE v.project_id = #{projectId} AND v.del_flag = 0 "
            + "<if test=\"!includeArchived\"> AND v.status != 'ARCHIVED'</if>"
            + " ORDER BY v.version_id DESC</script>")
    List<JiraVersion> selectVersionList(@Param("projectId") Long projectId,
                                         @Param("includeArchived") boolean includeArchived);

    /**
     * 项目内按名称查版本（唯一性校验用）
     */
    @Select("SELECT * FROM jira_version "
            + "WHERE project_id = #{projectId} AND name = #{name} AND del_flag = 0 LIMIT 1")
    JiraVersion selectByName(@Param("projectId") Long projectId, @Param("name") String name);

    /**
     * 物理删除（仅未发布且无 Issue 关联时；其余场景走逻辑删除 deleteById）
     */
    @Delete("DELETE FROM jira_version WHERE version_id = #{versionId} AND del_flag = 0")
    int deletePhysically(@Param("versionId") Long versionId);

    /**
     * 影响版本为指定版本的 Issue 数（删除前关联检查用）
     */
    @Select("SELECT COUNT(1) FROM jira_issue WHERE del_flag = 0"
            + " AND CONCAT(',', affected_version_ids, ',') LIKE CONCAT('%,', #{versionId}, ',%')")
    int countAffectedRefs(@Param("versionId") Long versionId);
}
