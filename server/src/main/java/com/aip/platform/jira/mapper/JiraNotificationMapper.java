package com.aip.platform.jira.mapper;

import com.aip.platform.jira.entity.JiraNotification;
import com.aip.platform.system.entity.User;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.Collection;
import java.util.List;

/**
 * JIRA 站内通知数据访问
 */
public interface JiraNotificationMapper extends BaseMapper<JiraNotification> {

    /**
     * 当前用户的通知分页（user_id + read_flag 走 idx_jn_user_read 索引）
     */
    @Select("<script>SELECT n.* FROM jira_notification n WHERE n.del_flag = 0 AND n.user_id = #{userId}"
            + "<if test=\"eventType != null and eventType != ''\"> AND n.event_type = #{eventType}</if>"
            + "<if test=\"readFlag != null\"> AND n.read_flag = #{readFlag}</if>"
            + " ORDER BY n.notification_id DESC</script>")
    IPage<JiraNotification> selectMyPage(IPage<JiraNotification> page,
                                         @Param("userId") Long userId,
                                         @Param("eventType") String eventType,
                                         @Param("readFlag") Integer readFlag);

    /**
     * 未读数（单表 COUNT，索引覆盖）
     */
    @Select("SELECT COUNT(1) FROM jira_notification "
            + "WHERE user_id = #{userId} AND read_flag = 0 AND del_flag = 0")
    long countUnread(@Param("userId") Long userId);

    /**
     * 批量标记已读（仅限本人的通知）
     */
    @Update("<script>UPDATE jira_notification SET read_flag = 1 "
            + "WHERE user_id = #{userId} AND read_flag = 0 AND del_flag = 0 "
            + "AND notification_id IN "
            + "<foreach item=\"id\" collection=\"ids\" open=\"(\" separator=\",\" close=\")\">#{id}</foreach>"
            + "</script>")
    int markRead(@Param("userId") Long userId, @Param("ids") Collection<Long> ids);

    /**
     * 全部标记已读
     */
    @Update("UPDATE jira_notification SET read_flag = 1 "
            + "WHERE user_id = #{userId} AND read_flag = 0 AND del_flag = 0")
    int markAllRead(@Param("userId") Long userId);

    /**
     * 按用户 ID 批量查用户（邮件通知收件人邮箱解析，直查不走数据权限）
     */
    @Select("<script>SELECT * FROM sys_user WHERE del_flag = 0 AND user_id IN "
            + "<foreach item=\"id\" collection=\"userIds\" open=\"(\" separator=\",\" close=\")\">#{id}</foreach>"
            + "</script>")
    List<User> selectUsersByIds(@Param("userIds") Collection<Long> userIds);
}
