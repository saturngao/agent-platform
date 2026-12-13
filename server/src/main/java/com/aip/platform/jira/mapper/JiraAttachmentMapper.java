package com.aip.platform.jira.mapper;

import com.aip.platform.jira.entity.JiraAttachment;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * JIRA Issue 附件数据访问
 */
public interface JiraAttachmentMapper extends BaseMapper<JiraAttachment> {

    /**
     * 某 Issue 的附件列表（上传人展示名联查 sys_user）
     */
    @Select("SELECT a.*, COALESCE(u.nickname, u.username, a.create_by) AS uploader_name "
            + "FROM jira_attachment a LEFT JOIN sys_user u ON a.create_by = u.username "
            + "WHERE a.issue_id = #{issueId} AND a.del_flag = 0 "
            + "ORDER BY a.attachment_id DESC")
    List<JiraAttachment> selectByIssue(@Param("issueId") Long issueId);
}
