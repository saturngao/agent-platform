package com.aip.platform.wiki.mapper;

import com.aip.platform.wiki.entity.WikiAttachment;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

/**
 * Wiki 附件数据访问
 */
public interface WikiAttachmentMapper extends BaseMapper<WikiAttachment> {

    /**
     * 某页面的附件列表（上传人展示名联查 sys_user）
     */
    @Select("SELECT a.*, COALESCE(u.nickname, u.username, a.create_by) AS uploader_name "
            + "FROM wiki_attachment a LEFT JOIN sys_user u ON a.create_by = u.username "
            + "WHERE a.page_id = #{pageId} AND a.del_flag = 0 "
            + "ORDER BY a.attachment_id DESC")
    List<WikiAttachment> selectByPage(@Param("pageId") Long pageId);

    /** 级联逻辑删除：页面全部附件 */
    @Update("UPDATE wiki_attachment SET del_flag = 2 WHERE page_id = #{pageId} AND del_flag = 0")
    int deleteByPage(@Param("pageId") Long pageId);

    /** 级联逻辑删除：空间下全部附件 */
    @Update("UPDATE wiki_attachment SET del_flag = 2 WHERE space_id = #{spaceId} AND del_flag = 0")
    int deleteBySpace(@Param("spaceId") Long spaceId);
}
