package com.aip.platform.wiki.service;

import com.aip.platform.common.PageQuery;
import com.aip.platform.common.PageResult;
import com.aip.platform.wiki.entity.WikiSpace;
import com.aip.platform.wiki.entity.WikiSpaceMember;

import java.util.List;

/**
 * Wiki 知识空间服务
 */
public interface IWikiSpaceService {

    /** 分页查询空间（数据权限过滤：PUBLIC + 自己为成员的空间） */
    PageResult<WikiSpace> selectPage(PageQuery query, WikiSpace q);

    /** 不分页查询空间（下拉） */
    List<WikiSpace> selectList(WikiSpace q);

    /** 空间详情（含成员数/页面数/关联 JIRA 项目信息，读权限校验） */
    WikiSpace selectById(Long spaceId);

    /** 按空间键查询（读权限校验；静态路由 /wiki/page/:spaceKey 用） */
    WikiSpace selectByKey(String spaceKey);

    /** 创建空间（键唯一与格式校验，创建者自动 ADMIN） */
    WikiSpace insertSpace(WikiSpace space);

    /** 更新空间（键不可修改；仅空间管理员） */
    int updateSpace(WikiSpace space);

    /** 批量逻辑删除空间（级联页面/版本/附件记录；仅空间管理员） */
    int deleteSpaces(List<Long> ids);

    /** 空间成员列表（读权限校验） */
    List<WikiSpaceMember> selectMembers(Long spaceId);

    /** 添加空间成员（仅 ADMIN） */
    int insertMember(WikiSpaceMember member);

    /** 更新成员角色（仅 ADMIN） */
    int updateMember(WikiSpaceMember member);

    /** 移除空间成员（仅 ADMIN） */
    int deleteMember(Long memberId);

    /** JIRA 侧只读入口：按项目 ID 查关联空间（无关联返回 null） */
    WikiSpace findByJiraProject(Long projectId);
}
