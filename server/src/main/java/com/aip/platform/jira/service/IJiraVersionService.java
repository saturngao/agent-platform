package com.aip.platform.jira.service;

import com.aip.platform.jira.entity.JiraIssue;
import com.aip.platform.jira.entity.JiraVersion;

import java.util.List;
import java.util.Map;

/**
 * JIRA 版本（Release）服务
 */
public interface IJiraVersionService {

    /** 项目版本列表（含修复/影响版本聚合统计；归档默认隐藏） */
    List<JiraVersion> selectVersions(Long projectId, boolean includeArchived);

    /** 版本详情（含按修复版本聚合的状态类别统计与修复 Issue 列表） */
    JiraVersion selectVersionDetail(Long versionId);

    /** 加载版本并校验存在（未删除）；不存在抛业务异常 */
    JiraVersion requireVersion(Long versionId);

    /** 创建版本（项目内名称唯一，初始 UNRELEASED） */
    JiraVersion insertVersion(JiraVersion version);

    /** 编辑版本（仅未发布版本可编辑；发布后只读） */
    int updateVersion(JiraVersion version);

    /**
     * 删除版本：仅未发布且无 Issue 关联时可物理删除；未发布但有关联需 confirmed=true
     * 才执行逻辑删除；已发布/已归档版本删除被阻止（建议改用归档）
     */
    int deleteVersion(Long versionId, boolean confirmed);

    /**
     * 发布版本：修复版本为该版本且未完成的 Issue 必须已被移出，或明确允许遗留（allowLeftover）；
     * 发布后状态 RELEASED、发布时间被记录；发布说明（若为空则自动生成草稿）固定为只读快照
     */
    int releaseVersion(Long versionId, boolean allowLeftover);

    /** 归档版本（未发布或已发布均可；归档后在版本下拉与路线图中隐藏） */
    int archiveVersion(Long versionId);

    /** 按修复版本 Issue 的类型与摘要自动生成发布说明草稿（仅未发布版本可生成） */
    JiraVersion generateNotes(Long versionId);

    /** 编辑保存发布说明（仅未发布版本可改；发布后为只读快照） */
    int updateNotes(Long versionId, String notesMd);

    /**
     * 路线图时间线数据：项目内（非归档）版本 + Epic + 有日期 Issue（逾期标记），
     * 可选经办人过滤（泳道）；无日期 Issue 不返回
     */
    Map<String, Object> selectRoadmap(Long projectId, Long assigneeId);

    /**
     * Issue 提交的修复/影响版本引用校验：存在、属于同项目、未归档；
     * 修复版本新增引用不允许指向已发布版本（oldFixVersionIds 为编辑前值，存量引用放行）
     */
    void assertVersionReferences(Long projectId, String fixVersionIds, String affectedVersionIds,
                                 String oldFixVersionIds);
}
