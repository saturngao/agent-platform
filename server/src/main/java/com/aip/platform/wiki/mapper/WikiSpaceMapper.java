package com.aip.platform.wiki.mapper;

import com.aip.platform.wiki.entity.WikiSpace;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * Wiki 知识空间数据访问（复杂查询使用 @Select + script 动态 SQL，不引入 XML）
 */
public interface WikiSpaceMapper extends BaseMapper<WikiSpace> {

    /** 查询列：成员数/页面数统计 + 关联 JIRA 项目信息（项目删除后为空） */
    String SPACE_COLUMNS = "SELECT s.*, "
            + "(SELECT COUNT(1) FROM wiki_space_member m WHERE m.space_id = s.space_id AND m.del_flag = 0) AS member_count, "
            + "(SELECT COUNT(1) FROM wiki_page p WHERE p.space_id = s.space_id AND p.del_flag = 0) AS page_count, "
            + "jp.project_key AS jira_project_key, jp.name AS jira_project_name "
            + "FROM wiki_space s "
            + "LEFT JOIN jira_project jp ON jp.project_id = s.jira_project_id AND jp.del_flag = 0 "
            + "WHERE s.del_flag = 0 ";

    /**
     * 动态条件 + 数据权限（design D2：非超管仅可见 PUBLIC 空间或自己为成员的空间）
     */
    String SPACE_CONDITIONS =
            "<if test=\"q.name != null and q.name != ''\"> AND s.name LIKE concat('%', #{q.name}, '%')</if>"
                    + "<if test=\"q.spaceKey != null and q.spaceKey != ''\"> AND s.space_key = #{q.spaceKey}</if>"
                    + "<if test=\"q.visibility != null and q.visibility != ''\"> AND s.visibility = #{q.visibility}</if>"
                    + "<if test=\"!isAdmin\"> AND (s.visibility = 'PUBLIC'"
                    + " OR EXISTS (SELECT 1 FROM wiki_space_member m2 WHERE m2.space_id = s.space_id"
                    + " AND m2.user_id = #{userId} AND m2.del_flag = 0))</if>"
                    + " ORDER BY s.space_id DESC";

    /** 分页查询空间 */
    @Select("<script>" + SPACE_COLUMNS + SPACE_CONDITIONS + "</script>")
    IPage<WikiSpace> selectSpacePage(IPage<WikiSpace> page, @Param("q") WikiSpace q,
                                     @Param("isAdmin") boolean isAdmin, @Param("userId") Long userId);

    /** 不分页查询空间（下拉） */
    @Select("<script>" + SPACE_COLUMNS + SPACE_CONDITIONS + "</script>")
    List<WikiSpace> selectSpaceList(@Param("q") WikiSpace q,
                                    @Param("isAdmin") boolean isAdmin, @Param("userId") Long userId);

    /** 按空间键查询（大小写不敏感查重用；等值比较依赖库 collation 不区分大小写） */
    @Select("SELECT * FROM wiki_space WHERE UPPER(space_key) = UPPER(#{spaceKey}) AND del_flag = 0 LIMIT 1")
    WikiSpace selectBySpaceKey(@Param("spaceKey") String spaceKey);

    /** 查询关联了指定 JIRA 项目的空间（JIRA 侧只读调用） */
    @Select("SELECT * FROM wiki_space WHERE jira_project_id = #{projectId} AND del_flag = 0 LIMIT 1")
    WikiSpace selectByJiraProject(@Param("projectId") Long projectId);
}
