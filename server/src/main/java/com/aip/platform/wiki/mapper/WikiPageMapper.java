package com.aip.platform.wiki.mapper;

import com.aip.platform.wiki.entity.WikiPage;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

/**
 * Wiki 页面数据访问
 */
public interface WikiPageMapper extends BaseMapper<WikiPage> {

    /**
     * 页面查询列：最后编辑人展示名联查 sys_user
     */
    String PAGE_COLUMNS = "SELECT p.*, COALESCE(u.nickname, u.update_by) AS last_editor_name "
            + "FROM wiki_page p LEFT JOIN sys_user u ON u.username = p.update_by "
            + "WHERE p.del_flag = 0 ";

    /** 子级列表（带排序；详情树/子页用） */
    @Select("SELECT * FROM wiki_page WHERE parent_id = #{parentId} AND space_id = #{spaceId}"
            + " AND del_flag = 0 ORDER BY sort ASC, page_id ASC")
    List<WikiPage> selectChildren(@Param("spaceId") Long spaceId, @Param("parentId") Long parentId);

    /** 同空间全部未删除页面（前端组树用） */
    @Select("SELECT page_id, space_id, parent_id, title, version, sort, del_flag,"
            + " create_by, create_time, update_by, update_time FROM wiki_page"
            + " WHERE space_id = #{spaceId} AND del_flag = 0 ORDER BY sort ASC, page_id ASC")
    List<WikiPage> selectTree(@Param("spaceId") Long spaceId);

    /** 页面详情（含 content / content_text + 最后编辑人名） */
    @Select(PAGE_COLUMNS + " AND p.page_id = #{pageId} LIMIT 1")
    WikiPage selectDetail(@Param("pageId") Long pageId);

    /**
     * 乐观锁保存（design D5：手写 SQL，不用 @Version）
     *
     * @return 影响行数（0 = 版本冲突）
     */
    @Update("UPDATE wiki_page SET title = #{title}, content = #{content},"
            + " content_text = #{contentText}, version = version + 1,"
            + " update_by = #{updateBy}, update_time = NOW()"
            + " WHERE page_id = #{pageId} AND version = #{baseVersion} AND del_flag = 0")
    int updateWithVersion(@Param("pageId") Long pageId, @Param("title") String title,
                          @Param("content") String content, @Param("contentText") String contentText,
                          @Param("updateBy") String updateBy, @Param("baseVersion") Long baseVersion);

    /**
     * 关键词搜索（LIKE 匹配 title + content_text，SQL 层叠加可见空间过滤）
     */
    String SEARCH_COLUMNS = "SELECT p.page_id, p.space_id, p.parent_id, p.title, p.version, p.sort,"
            + " p.update_by, p.update_time, s.space_key, COALESCE(u.nickname, p.update_by) AS last_editor_name "
            + "FROM wiki_page p "
            + "JOIN wiki_space s ON s.space_id = p.space_id AND s.del_flag = 0 "
            + "LEFT JOIN sys_user u ON u.username = p.update_by "
            + "WHERE p.del_flag = 0 ";
    String SEARCH_CONDITIONS =
            " AND (p.title LIKE concat('%', #{kw}, '%') OR p.content_text LIKE concat('%', #{kw}, '%'))"
                    + "<if test=\"spaceId != null\"> AND p.space_id = #{spaceId}</if>"
                    + "<if test=\"!isAdmin\"> AND (s.visibility = 'PUBLIC'"
                    + " OR EXISTS (SELECT 1 FROM wiki_space_member m WHERE m.space_id = p.space_id"
                    + " AND m.user_id = #{userId} AND m.del_flag = 0))</if>"
                    + " ORDER BY p.update_time DESC LIMIT 50";

    @Select("<script>" + SEARCH_COLUMNS + SEARCH_CONDITIONS + "</script>")
    List<WikiPage> searchPages(@Param("kw") String kw, @Param("spaceId") Long spaceId,
                               @Param("isAdmin") boolean isAdmin, @Param("userId") Long userId);

    /** 空间首页：第一个根级页面（无 spaceKey/pageId 的跳转目标） */
    @Select("SELECT * FROM wiki_page WHERE space_id = #{spaceId} AND parent_id = 0"
            + " AND del_flag = 0 ORDER BY sort ASC, page_id ASC LIMIT 1")
    WikiPage selectFirstRootPage(@Param("spaceId") Long spaceId);

    /** 取单页（回溯链的一步；面包屑由 Service 循环调用，兼容 MySQL 5.7） */
    @Select("SELECT page_id, space_id, parent_id, title, version, sort, del_flag FROM wiki_page"
            + " WHERE page_id = #{pageId} AND del_flag = 0 LIMIT 1")
    WikiPage selectBrief(@Param("pageId") Long pageId);

    /** 级联逻辑删除：空间下全部页面（删空间用） */
    @Update("UPDATE wiki_page SET del_flag = 2 WHERE space_id = #{spaceId} AND del_flag = 0")
    int deleteBySpace(@Param("spaceId") Long spaceId);
}
