package com.aip.platform.jira.mapper;

import com.aip.platform.jira.entity.JiraProject;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

/**
 * JIRA 项目数据访问（复杂查询使用 @Select + script 动态 SQL，不引入 XML）
 */
public interface JiraProjectMapper extends BaseMapper<JiraProject> {

    /** 查询列：附带成员数统计 */
    String PROJECT_COLUMNS = "SELECT p.*, "
            + "(SELECT COUNT(1) FROM jira_project_member m WHERE m.project_id = p.project_id AND m.del_flag = 0) AS member_count "
            + "FROM jira_project p WHERE p.del_flag = 0 ";

    /** 动态条件 + 数据权限（非超管仅可见负责人为本人的项目或本人为成员的项目） */
    String PROJECT_CONDITIONS =
            "<if test=\"q.name != null and q.name != ''\"> AND p.name LIKE concat('%', #{q.name}, '%')</if>"
                    + "<if test=\"q.projectKey != null and q.projectKey != ''\"> AND p.project_key = #{q.projectKey}</if>"
                    + "<if test=\"q.type != null and q.type != ''\"> AND p.type = #{q.type}</if>"
                    + "<if test=\"q.status != null and q.status != ''\"> AND p.status = #{q.status}</if>"
                    + "<if test=\"!isAdmin\"> AND (p.owner_id = #{userId}"
                    + " OR EXISTS (SELECT 1 FROM jira_project_member m2 WHERE m2.project_id = p.project_id"
                    + " AND m2.user_id = #{userId} AND m2.del_flag = 0))</if>"
                    + " ORDER BY p.project_id DESC";

    /**
     * 分页查询项目
     */
    @Select("<script>" + PROJECT_COLUMNS + PROJECT_CONDITIONS + "</script>")
    IPage<JiraProject> selectProjectPage(IPage<JiraProject> page, @Param("q") JiraProject q,
                                         @Param("isAdmin") boolean isAdmin, @Param("userId") Long userId);

    /**
     * 不分页查询项目（下拉/导出）
     */
    @Select("<script>" + PROJECT_COLUMNS + PROJECT_CONDITIONS + "</script>")
    List<JiraProject> selectProjectList(@Param("q") JiraProject q,
                                        @Param("isAdmin") boolean isAdmin, @Param("userId") Long userId);

    /**
     * 原子递增 Issue 序号，并把新值登记为当前连接的 LAST_INSERT_ID
     */
    @Update("UPDATE jira_project SET issue_seq = LAST_INSERT_ID(issue_seq + 1) "
            + "WHERE project_id = #{projectId} AND del_flag = 0")
    int increaseIssueSeq(@Param("projectId") Long projectId);

    /**
     * 读取当前连接最近一次 LAST_INSERT_ID（与 increaseIssueSeq 在同一事务/连接内使用）
     */
    @Select("SELECT LAST_INSERT_ID()")
    Long selectLastInsertId();
}
