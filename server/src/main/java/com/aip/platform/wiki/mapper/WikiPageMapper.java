package com.aip.platform.wiki.mapper;

import com.aip.platform.wiki.dto.WikiPageQueryDTO;
import com.aip.platform.wiki.entity.WikiPage;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 页面 Mapper
 *
 * <p>查询统一使用注解 SQL（@Select + &lt;script&gt;），不额外维护 xml；
 * 注解 SQL 不会自动追加逻辑删除条件，因此显式限定 del_flag = 0。</p>
 */
public interface WikiPageMapper extends BaseMapper<WikiPage> {

    /**
     * 分页查询页面列表（空间 + 文档类型 + 来源类型 + 标题关键字组合过滤）
     */
    @Select("<script>"
            + "SELECT * FROM wiki_page "
            + "<where>"
            + "  del_flag = 0"
            + "  <if test='q.spaceId != null'>AND space_id = #{q.spaceId}</if>"
            + "  <if test='q.docType != null and q.docType != \"\"'>AND doc_type = #{q.docType}</if>"
            + "  <if test='q.sourceType != null and q.sourceType != \"\"'>AND source_type = #{q.sourceType}</if>"
            + "  <if test='q.title != null and q.title != \"\"'>"
            + "    AND title LIKE concat('%', #{q.title}, '%')"
            + "  </if>"
            + "</where>"
            + " ORDER BY space_id ASC, parent_id ASC, sort_order ASC, page_id ASC"
            + "</script>")
    IPage<WikiPage> selectPageByQuery(IPage<WikiPage> page, @Param("q") WikiPageQueryDTO q);

    /**
     * 查询空间内的全部有效页面（页面树数据源）
     */
    @Select("SELECT * FROM wiki_page "
            + "WHERE space_id = #{spaceId} AND del_flag = 0 "
            + "ORDER BY parent_id ASC, sort_order ASC, page_id ASC")
    List<WikiPage> selectValidBySpaceId(@Param("spaceId") Long spaceId);

    /**
     * 查询某页面下的全部有效子页面（删除保护）
     */
    @Select("SELECT * FROM wiki_page "
            + "WHERE parent_id = #{parentId} AND del_flag = 0 "
            + "ORDER BY sort_order ASC, page_id ASC")
    List<WikiPage> selectValidByParentId(@Param("parentId") Long parentId);

    /**
     * 查询某仓库下的全部有效页面（AST 清单导入的页面聚合与稳定排序数据源）
     */
    @Select("SELECT * FROM wiki_page "
            + "WHERE repo_id = #{repoId} AND del_flag = 0 "
            + "ORDER BY page_id ASC")
    List<WikiPage> selectValidByRepoId(@Param("repoId") String repoId);
}
