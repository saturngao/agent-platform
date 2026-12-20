package com.aip.platform.wiki.mapper;

import com.aip.platform.wiki.entity.WikiPageVersion;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

/**
 * Wiki 页面版本快照数据访问
 */
public interface WikiPageVersionMapper extends BaseMapper<WikiPageVersion> {

    /** 版本历史列表（按版本号降序；联查编辑人展示名） */
    @Select("SELECT v.*, COALESCE(u.nickname, v.create_by) AS editor_name FROM wiki_page_version v "
            + "LEFT JOIN sys_user u ON u.username = v.create_by "
            + "WHERE v.page_id = #{pageId} AND v.del_flag = 0 "
            + "ORDER BY v.version DESC")
    List<com.aip.platform.wiki.vo.WikiPageVersionVO> selectVersionsByPage(@Param("pageId") Long pageId);

    /** 查询指定版本快照（联查编辑人展示名） */
    @Select("SELECT v.*, COALESCE(u.nickname, v.create_by) AS editor_name FROM wiki_page_version v "
            + "LEFT JOIN sys_user u ON u.username = v.create_by "
            + "WHERE v.page_id = #{pageId} AND v.version = #{version} AND v.del_flag = 0 LIMIT 1")
    com.aip.platform.wiki.vo.WikiPageVersionVO selectVersion(@Param("pageId") Long pageId,
                                                             @Param("version") Long version);

    /** 级联逻辑删除：页面全部版本 */
    @Update("UPDATE wiki_page_version SET del_flag = 2 WHERE page_id = #{pageId} AND del_flag = 0")
    int deleteByPage(@Param("pageId") Long pageId);

    /** 级联逻辑删除：空间下全部版本（冗余 space_id 列，一条 SQL） */
    @Update("UPDATE wiki_page_version SET del_flag = 2 WHERE space_id = #{spaceId} AND del_flag = 0")
    int deleteBySpace(@Param("spaceId") Long spaceId);
}
