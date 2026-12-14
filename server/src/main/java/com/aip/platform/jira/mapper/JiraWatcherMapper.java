package com.aip.platform.jira.mapper;

import com.aip.platform.jira.entity.JiraWatcher;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

/**
 * JIRA Issue 关注者数据访问
 *
 * <p>uk(issue_id,user_id) 与逻辑删除共存：取关置 del_flag=2 后重新关注须复活原行，
 * 直接插入会撞唯一键（与 jira_field 键复活同思路）。</p>
 */
public interface JiraWatcherMapper extends BaseMapper<JiraWatcher> {

    /**
     * 某 Issue 的关注者列表（含用户展示名）
     */
    @Select("SELECT w.*, u.username AS user_name, COALESCE(u.nickname, u.username) AS nickname "
            + "FROM jira_watcher w LEFT JOIN sys_user u ON w.user_id = u.user_id "
            + "WHERE w.issue_id = #{issueId} AND w.del_flag = 0 "
            + "ORDER BY w.watcher_id ASC")
    List<JiraWatcher> selectWatchers(@Param("issueId") Long issueId);

    /**
     * 某 Issue 的关注者用户 ID 列表（通知接收人计算用）
     */
    @Select("SELECT user_id FROM jira_watcher WHERE issue_id = #{issueId} AND del_flag = 0")
    List<Long> selectWatcherUserIds(@Param("issueId") Long issueId);

    /**
     * 查询任意状态的行（含已取关，复活用）
     */
    @Select("SELECT * FROM jira_watcher WHERE issue_id = #{issueId} AND user_id = #{userId} LIMIT 1")
    JiraWatcher selectAny(@Param("issueId") Long issueId, @Param("userId") Long userId);

    /**
     * 复活已取关的行
     */
    @Update("UPDATE jira_watcher SET del_flag = 0 WHERE watcher_id = #{watcherId}")
    int resurrect(@Param("watcherId") Long watcherId);
}
