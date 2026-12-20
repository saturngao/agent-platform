package com.aip.platform.wiki.mapper;

import com.aip.platform.wiki.entity.WikiSpaceMember;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * Wiki 空间成员数据访问
 */
public interface WikiSpaceMemberMapper extends BaseMapper<WikiSpaceMember> {

    /**
     * 某空间的成员列表（用户展示名联查 sys_user）
     */
    @Select("SELECT m.*, u.username AS username, COALESCE(u.nickname, u.username) AS nickname "
            + "FROM wiki_space_member m LEFT JOIN sys_user u ON m.user_id = u.user_id "
            + "WHERE m.space_id = #{spaceId} AND m.del_flag = 0 "
            + "ORDER BY m.member_id ASC")
    List<WikiSpaceMember> selectMembersBySpace(@Param("spaceId") Long spaceId);

    /** 查询用户在某空间的成员记录（无则 null） */
    @Select("SELECT * FROM wiki_space_member WHERE space_id = #{spaceId} AND user_id = #{userId}"
            + " AND del_flag = 0 LIMIT 1")
    WikiSpaceMember selectMember(@Param("spaceId") Long spaceId, @Param("userId") Long userId);
}
