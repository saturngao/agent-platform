package com.aip.platform.wiki.mapper;

import com.aip.platform.wiki.entity.WikiAttachment;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

/**
 * 附件 Mapper
 *
 * <p>查询统一使用注解 SQL，不额外维护 xml；注解 SQL 不会自动追加逻辑删除条件，
 * 因此显式限定 del_flag = 0，保证“有效附件”语义在查询层统一。</p>
 */
public interface WikiAttachmentMapper extends BaseMapper<WikiAttachment> {

    /**
     * 查询页面下的全部有效附件
     */
    @Select("SELECT * FROM wiki_attachment "
            + "WHERE page_id = #{pageId} AND del_flag = 0 "
            + "ORDER BY attachment_id ASC")
    List<WikiAttachment> selectValidByPageId(@Param("pageId") Long pageId);

    /**
     * 查询单个有效附件
     */
    @Select("SELECT * FROM wiki_attachment "
            + "WHERE attachment_id = #{attachmentId} AND del_flag = 0")
    WikiAttachment selectValidById(@Param("attachmentId") Long attachmentId);

    /**
     * 页面删除时连带逻辑删除该页面的全部有效附件（与页面删除处于同一事务）
     *
     * @return 被逻辑删除的附件条数
     */
    @Update("UPDATE wiki_attachment SET del_flag = 2 "
            + "WHERE page_id = #{pageId} AND del_flag = 0")
    int markDeletedByPageId(@Param("pageId") Long pageId);
}
