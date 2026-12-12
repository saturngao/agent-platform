package com.aip.platform.jira.service;

import com.aip.platform.common.PageQuery;
import com.aip.platform.common.PageResult;
import com.aip.platform.jira.entity.JiraProject;
import com.aip.platform.jira.entity.JiraProjectMember;

import java.util.List;

/**
 * JIRA 项目服务
 */
public interface IJiraProjectService {

    /** 分页查询项目（数据权限过滤） */
    PageResult<JiraProject> selectPage(PageQuery query, JiraProject q);

    /** 不分页查询项目（下拉） */
    List<JiraProject> selectList(JiraProject q);

    /** 项目详情（含成员数） */
    JiraProject selectById(Long projectId);

    /** 创建项目（键校验 + 预置类型/状态 + 创建者为管理员成员） */
    JiraProject insertProject(JiraProject project);

    /** 更新项目（键不可修改） */
    int updateProject(JiraProject project);

    /** 批量逻辑删除项目 */
    int deleteProjects(List<Long> ids);

    /** 归档/恢复项目（归档后只读） */
    int archive(Long projectId, boolean archive);

    /** 项目成员列表 */
    List<JiraProjectMember> selectMembers(Long projectId);

    /** 添加项目成员 */
    int insertMember(JiraProjectMember member);

    /** 更新成员角色 */
    int updateMember(JiraProjectMember member);

    /** 移除项目成员 */
    int deleteMember(Long memberId);

    /** 加载项目并校验存在（未删除）；不存在抛业务异常 */
    JiraProject requireProject(Long projectId);

    /** 校验当前用户可见该项目（超管/负责人/成员），否则抛业务异常 */
    void assertProjectVisible(Long projectId);

    /** 校验当前用户可在该项目创建/编辑 Issue（超管/非访客成员） */
    void assertIssueWritable(Long projectId);

    /** 校验当前用户为项目管理员（超管/ADMIN 成员） */
    void assertProjectAdmin(Long projectId);
}
