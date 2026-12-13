package com.aip.platform.jira.service.impl;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import com.aip.platform.common.BusinessException;
import com.aip.platform.common.SecurityUtils;
import com.aip.platform.jira.JiraConstants;
import com.aip.platform.jira.entity.JiraEpic;
import com.aip.platform.jira.entity.JiraIssue;
import com.aip.platform.jira.entity.JiraProject;
import com.aip.platform.jira.entity.JiraVersion;
import com.aip.platform.jira.mapper.JiraEpicMapper;
import com.aip.platform.jira.mapper.JiraIssueMapper;
import com.aip.platform.jira.mapper.JiraVersionMapper;
import com.aip.platform.jira.service.IJiraProjectService;
import com.aip.platform.jira.service.IJiraVersionService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * JIRA 版本业务实现（CRUD / 发布 / 归档 / 发布说明 / 路线图数据）
 *
 * <p>版本聚合统计实时查询不落中间表（design D2）；发布校验以修复版本为口径；
 * 发布后版本与发布说明均只读（spec releases-roadmap）。</p>
 */
@Service
@RequiredArgsConstructor
public class JiraVersionServiceImpl implements IJiraVersionService {

    private final JiraVersionMapper versionMapper;
    private final JiraIssueMapper issueMapper;
    private final JiraEpicMapper epicMapper;
    private final IJiraProjectService projectService;

    @Override
    public List<JiraVersion> selectVersions(Long projectId, boolean includeArchived) {
        if (projectId == null) {
            throw new BusinessException("项目ID不能为空");
        }
        projectService.assertProjectVisible(projectId);
        List<JiraVersion> rows = versionMapper.selectVersionList(projectId, includeArchived);
        for (JiraVersion v : rows) {
            fillOpenCount(v);
        }
        return rows;
    }

    @Override
    public JiraVersion selectVersionDetail(Long versionId) {
        JiraVersion version = requireVersion(versionId);
        projectService.assertProjectVisible(version.getProjectId());

        List<JiraIssue> fixIssues = issueMapper.selectIssuesByFixVersion(versionId);
        version.setFixIssues(fixIssues);
        Map<String, Long> categoryCounts = new LinkedHashMap<>();
        for (JiraIssue issue : fixIssues) {
            String category = StrUtil.blankToDefault(issue.getStatusCategory(), JiraConstants.CATEGORY_TODO);
            categoryCounts.merge(category, 1L, Long::sum);
        }
        int done = categoryCounts.getOrDefault(JiraConstants.CATEGORY_DONE, 0L).intValue();
        Map<String, Object> stat = new LinkedHashMap<>();
        stat.put("total", fixIssues.size());
        for (String category : new String[]{JiraConstants.CATEGORY_TODO, JiraConstants.CATEGORY_DOING,
                JiraConstants.CATEGORY_DONE}) {
            stat.put(category, categoryCounts.getOrDefault(category, 0L));
        }
        version.setFixStat(stat);
        version.setIssueCount(fixIssues.size());
        version.setDoneCount(done);
        version.setOpenCount(fixIssues.size() - done);
        version.setAffectedCount(versionMapper.countAffectedRefs(versionId));
        return version;
    }

    @Override
    public JiraVersion requireVersion(Long versionId) {
        if (versionId == null) {
            throw new BusinessException("版本ID不能为空");
        }
        JiraVersion version = versionMapper.selectById(versionId);
        if (version == null) {
            throw new BusinessException("版本不存在或已被删除");
        }
        return version;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public JiraVersion insertVersion(JiraVersion version) {
        if (version == null || version.getProjectId() == null) {
            throw new BusinessException("所属项目不能为空");
        }
        if (StrUtil.isBlank(version.getName()) || version.getName().trim().isEmpty()) {
            throw new BusinessException("版本名称不能为空");
        }
        JiraProject project = projectService.requireProject(version.getProjectId());
        if (JiraConstants.PROJECT_ARCHIVED.equals(project.getStatus())) {
            throw new BusinessException("项目已归档，无法创建版本");
        }
        projectService.assertIssueWritable(version.getProjectId());
        assertNameUnique(version.getProjectId(), version.getName().trim(), null);

        version.setVersionId(null);
        version.setName(version.getName().trim());
        version.setStatus(JiraConstants.VERSION_UNRELEASED);
        version.setReleasedAt(null);
        version.setNotesMd(null);
        versionMapper.insert(version);
        return version;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int updateVersion(JiraVersion version) {
        if (version == null || version.getVersionId() == null) {
            throw new BusinessException("版本ID不能为空");
        }
        JiraVersion db = requireVersion(version.getVersionId());
        assertUnreleased(db, "已发布的版本不可编辑");
        projectService.assertIssueWritable(db.getProjectId());
        if (StrUtil.isNotBlank(version.getName())) {
            if (version.getName().trim().isEmpty()) {
                throw new BusinessException("版本名称不能为空");
            }
            assertNameUnique(db.getProjectId(), version.getName().trim(), db.getVersionId());
        }
        // 项目/状态/发布时间/发布说明不随编辑变更（发布说明走专用接口，含只读快照约束）
        version.setProjectId(null);
        version.setStatus(null);
        version.setReleasedAt(null);
        version.setNotesMd(null);
        return versionMapper.updateById(version);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int deleteVersion(Long versionId, boolean confirmed) {
        JiraVersion version = requireVersion(versionId);
        if (JiraConstants.VERSION_RELEASED.equals(version.getStatus())) {
            throw new BusinessException("已发布的版本不可删除，建议改用归档");
        }
        if (JiraConstants.VERSION_ARCHIVED.equals(version.getStatus())) {
            throw new BusinessException("已归档的版本不可删除");
        }
        projectService.assertIssueWritable(version.getProjectId());

        List<JiraIssue> fixIssues = issueMapper.selectIssuesByFixVersion(versionId);
        int affectedRefs = versionMapper.countAffectedRefs(versionId);
        if (fixIssues.isEmpty() && affectedRefs == 0) {
            // 未发布且无 Issue 关联：物理删除
            return versionMapper.deletePhysically(versionId);
        }
        if (!confirmed) {
            throw new BusinessException("该版本仍被 " + (fixIssues.size() + affectedRefs)
                    + " 个 Issue 关联，确认后执行逻辑删除（历史数据可在版本列表（含归档）中查）");
        }
        return versionMapper.deleteById(versionId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int releaseVersion(Long versionId, boolean allowLeftover) {
        JiraVersion version = requireVersion(versionId);
        if (JiraConstants.VERSION_RELEASED.equals(version.getStatus())) {
            throw new BusinessException("版本已发布");
        }
        if (JiraConstants.VERSION_ARCHIVED.equals(version.getStatus())) {
            throw new BusinessException("版本已归档，无法发布");
        }
        projectService.assertIssueWritable(version.getProjectId());

        // 发布校验：修复版本为该版本且未完成的 Issue 必须已被移出，或明确允许遗留（spec）
        List<String> unfinished = issueMapper.selectUnfinishedFixIssueNos(versionId);
        if (!unfinished.isEmpty() && !allowLeftover) {
            throw new BusinessException("版本仍有未完成的 Issue：" + String.join("、", unfinished)
                    + "（请先将它们移出该版本，或勾选“允许遗留”）");
        }

        // 发布说明随发布固定为只读快照：为空时自动生成草稿（spec 发布说明）
        if (StrUtil.isBlank(version.getNotesMd())) {
            String draft = buildNotesDraft(version, issueMapper.selectIssuesByFixVersion(versionId));
            JiraVersion notes = new JiraVersion();
            notes.setVersionId(versionId);
            notes.setNotesMd(draft);
            versionMapper.updateById(notes);
        }

        JiraVersion patch = new JiraVersion();
        patch.setVersionId(versionId);
        patch.setStatus(JiraConstants.VERSION_RELEASED);
        patch.setReleasedAt(LocalDateTime.now());
        return versionMapper.updateById(patch);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int archiveVersion(Long versionId) {
        JiraVersion version = requireVersion(versionId);
        if (JiraConstants.VERSION_ARCHIVED.equals(version.getStatus())) {
            throw new BusinessException("版本已归档，无需重复归档");
        }
        projectService.assertIssueWritable(version.getProjectId());
        JiraVersion patch = new JiraVersion();
        patch.setVersionId(versionId);
        patch.setStatus(JiraConstants.VERSION_ARCHIVED);
        return versionMapper.updateById(patch);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public JiraVersion generateNotes(Long versionId) {
        JiraVersion version = requireVersion(versionId);
        if (JiraConstants.VERSION_RELEASED.equals(version.getStatus())) {
            throw new BusinessException("版本已发布，发布说明为只读快照，不可重新生成");
        }
        projectService.assertIssueWritable(version.getProjectId());

        String draft = buildNotesDraft(version, issueMapper.selectIssuesByFixVersion(versionId));
        JiraVersion patch = new JiraVersion();
        patch.setVersionId(versionId);
        patch.setNotesMd(draft);
        versionMapper.updateById(patch);
        return requireVersion(versionId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int updateNotes(Long versionId, String notesMd) {
        JiraVersion version = requireVersion(versionId);
        if (JiraConstants.VERSION_RELEASED.equals(version.getStatus())) {
            throw new BusinessException("版本已发布，发布说明为只读快照，不可修改");
        }
        if (JiraConstants.VERSION_ARCHIVED.equals(version.getStatus())) {
            throw new BusinessException("版本已归档，发布说明不可修改");
        }
        projectService.assertIssueWritable(version.getProjectId());
        JiraVersion patch = new JiraVersion();
        patch.setVersionId(versionId);
        patch.setNotesMd(notesMd == null ? "" : notesMd);
        return versionMapper.updateById(patch);
    }

    @Override
    public Map<String, Object> selectRoadmap(Long projectId, Long assigneeId) {
        if (projectId == null) {
            throw new BusinessException("项目ID不能为空");
        }
        projectService.assertProjectVisible(projectId);

        LocalDate today = LocalDate.now();
        List<JiraIssue> issues = issueMapper.selectRoadmapIssues(projectId, assigneeId,
                SecurityUtils.isSuperAdmin(), SecurityUtils.getUserId());
        for (JiraIssue issue : issues) {
            issue.setOverdue(issue.getDueDate() != null
                    && issue.getDueDate().isBefore(today)
                    && !JiraConstants.CATEGORY_DONE.equals(issue.getStatusCategory()));
        }

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("versions", versionMapper.selectVersionList(projectId, false));
        data.put("epics", epicMapper.selectList(new LambdaQueryWrapper<JiraEpic>()
                .eq(JiraEpic::getProjectId, projectId)
                .orderByDesc(JiraEpic::getEpicId)));
        data.put("issues", issues);
        data.put("today", today.toString());
        return data;
    }

    @Override
    public void assertVersionReferences(Long projectId, String fixVersionIds, String affectedVersionIds,
                                         String oldFixVersionIds) {
        List<Long> fixIds = parseIds(fixVersionIds);
        List<Long> affectedIds = parseIds(affectedVersionIds);
        if (fixIds.isEmpty() && affectedIds.isEmpty()) {
            return;
        }
        if (projectId == null) {
            throw new BusinessException("所属项目不能为空");
        }
        Set<Long> all = new LinkedHashSet<>(fixIds);
        all.addAll(affectedIds);
        Map<Long, JiraVersion> found = versionMapper.selectBatchIds(all).stream()
                .collect(Collectors.toMap(JiraVersion::getVersionId, v -> v, (a, b) -> a));
        for (Long id : all) {
            JiraVersion v = found.get(id);
            if (v == null) {
                throw new BusinessException("版本不存在或已被删除：" + id);
            }
            if (!v.getProjectId().equals(projectId)) {
                throw new BusinessException("版本「" + v.getName() + "」不属于该项目");
            }
            if (JiraConstants.VERSION_ARCHIVED.equals(v.getStatus())) {
                throw new BusinessException("版本「" + v.getName() + "」已归档，不可选用");
            }
        }
        // 已发布版本不可再新增为修复版本（存量引用放行；spec 版本发布）
        Set<Long> oldFix = new LinkedHashSet<>(parseIds(oldFixVersionIds));
        for (Long id : fixIds) {
            if (oldFix.contains(id)) {
                continue;
            }
            JiraVersion v = found.get(id);
            if (JiraConstants.VERSION_RELEASED.equals(v.getStatus())) {
                throw new BusinessException("版本「" + v.getName() + "」已发布，不可再添加为修复版本");
            }
        }
    }

    // ==================== 私有辅助 ====================

    /** 列表行未完成数 = 修复版本 Issue 数 - 已完成数（子查询统计，服务层补差） */
    private static void fillOpenCount(JiraVersion v) {
        if (v.getIssueCount() == null) {
            v.setIssueCount(0);
        }
        int done = v.getDoneCount() == null ? 0 : v.getDoneCount();
        v.setDoneCount(done);
        v.setOpenCount(Math.max(0, v.getIssueCount() - done));
        if (v.getAffectedCount() == null) {
            v.setAffectedCount(0);
        }
    }

    /** 未发布校验（已归档同列只读） */
    private void assertUnreleased(JiraVersion version, String releasedMessage) {
        if (JiraConstants.VERSION_RELEASED.equals(version.getStatus())) {
            throw new BusinessException(releasedMessage);
        }
        if (JiraConstants.VERSION_ARCHIVED.equals(version.getStatus())) {
            throw new BusinessException("已归档的版本不可编辑");
        }
    }

    /** 项目内版本名唯一（排除自身） */
    private void assertNameUnique(Long projectId, String name, Long excludeVersionId) {
        JiraVersion exist = versionMapper.selectByName(projectId, name);
        if (exist != null && !exist.getVersionId().equals(excludeVersionId)) {
            throw new BusinessException("版本名称「" + name + "」已存在");
        }
    }

    /** 发布说明草稿：按 Issue 类型分组，每组列出编号与标题（spec：自动生成发布说明草稿） */
    private String buildNotesDraft(JiraVersion version, List<JiraIssue> fixIssues) {
        StringBuilder md = new StringBuilder("# ").append(version.getName()).append(" 发布说明\n\n");
        if (version.getReleaseDate() != null) {
            md.append("发布日期：").append(version.getReleaseDate()).append("\n\n");
        }
        if (CollUtil.isEmpty(fixIssues)) {
            md.append("（该版本暂无关联 Issue）\n");
            return md.toString();
        }
        Map<String, List<JiraIssue>> byType = new LinkedHashMap<>();
        for (JiraIssue issue : fixIssues) {
            byType.computeIfAbsent(StrUtil.blankToDefault(issue.getTypeName(), "未分类"),
                    k -> new ArrayList<>()).add(issue);
        }
        for (Map.Entry<String, List<JiraIssue>> entry : byType.entrySet()) {
            md.append("## ").append(entry.getKey()).append("\n");
            for (JiraIssue issue : entry.getValue()) {
                md.append("- ").append(issue.getIssueNo()).append(" ").append(issue.getTitle()).append("\n");
            }
            md.append("\n");
        }
        return md.toString().trim() + "\n";
    }

    private static List<Long> parseIds(String csv) {
        List<Long> ids = new ArrayList<>();
        if (StrUtil.isBlank(csv)) {
            return ids;
        }
        for (String s : csv.split(",")) {
            String t = s.trim();
            if (t.isEmpty()) {
                continue;
            }
            try {
                ids.add(Long.valueOf(t));
            } catch (NumberFormatException e) {
                throw new BusinessException("版本ID格式非法：" + t);
            }
        }
        return ids;
    }
}
