package com.aip.platform.jira.release;

import com.aip.platform.common.BusinessException;
import com.aip.platform.jira.entity.JiraIssue;
import com.aip.platform.jira.entity.JiraVersion;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 版本服务测试（spec releases-roadmap：CRUD / 发布校验 / 只读 / 聚合统计 / 说明快照）
 */
class JiraVersionServiceTest extends JiraReleaseH2Base {

    private JiraVersion newVersion(String name) {
        JiraVersion v = new JiraVersion();
        v.setProjectId(1L);
        v.setName(name);
        return v;
    }

    // ==================== 创建 / 列表 ====================

    @Test
    void createVersionAppearsInProjectList() {
        JiraVersion v = versionService.insertVersion(newVersion("v1.2.0"));
        assertNotNull(v.getVersionId());
        assertEquals("UNRELEASED", v.getStatus());

        List<JiraVersion> rows = versionService.selectVersions(1L, false);
        assertEquals(1, rows.size());
        assertEquals("v1.2.0", rows.get(0).getName());
        assertEquals(0, rows.get(0).getIssueCount());
    }

    @Test
    void duplicateNameInSameProjectRejected() {
        versionService.insertVersion(newVersion("v1.2.0"));
        BusinessException ex = assertThrows(BusinessException.class,
                () -> versionService.insertVersion(newVersion("v1.2.0")));
        assertTrue(ex.getMessage().contains("已存在"));
    }

    // ==================== 删除 ====================

    @Test
    void deleteReleasedVersionBlockedAndSuggestsArchive() {
        exec("INSERT INTO jira_version (version_id, project_id, name, status, del_flag) "
                + "VALUES (10, 1, 'v1.0.0', 'RELEASED', 0)");
        BusinessException ex = assertThrows(BusinessException.class,
                () -> versionService.deleteVersion(10L, false));
        assertTrue(ex.getMessage().contains("归档"));
        assertEquals(1, count("SELECT COUNT(1) FROM jira_version WHERE version_id = 10 AND del_flag = 0"));
    }

    @Test
    void deleteUnreleasedVersionWithRefsNeedsConfirmThenLogicalDelete() {
        exec("INSERT INTO jira_version (version_id, project_id, name, status, del_flag) "
                + "VALUES (11, 1, 'v0.9.0', 'UNRELEASED', 0)");
        exec("INSERT INTO jira_issue (issue_id, issue_no, project_id, issue_type_id, status_id,"
                + " title, fix_version_ids, del_flag) VALUES (101, 'NRM-1', 1, 31, 11, '标题', '11', 0)");
        // 未确认：拒绝并提示关联数
        BusinessException ex = assertThrows(BusinessException.class,
                () -> versionService.deleteVersion(11L, false));
        assertTrue(ex.getMessage().contains("1 个 Issue"));
        // 确认后逻辑删除
        versionService.deleteVersion(11L, true);
        assertEquals(0, count("SELECT COUNT(1) FROM jira_version WHERE version_id = 11 AND del_flag = 0"));
        assertEquals(1, count("SELECT COUNT(1) FROM jira_version WHERE version_id = 11 AND del_flag = 2"));
    }

    @Test
    void deleteUnreleasedVersionWithoutRefsDeletesPhysically() {
        exec("INSERT INTO jira_version (version_id, project_id, name, status, del_flag) "
                + "VALUES (12, 1, 'v0.8.0', 'UNRELEASED', 0)");
        versionService.deleteVersion(12L, false);
        assertEquals(0, count("SELECT COUNT(1) FROM jira_version WHERE version_id = 12"));
    }

    // ==================== 发布校验（spec 两场景） ====================

    @Test
    void releaseWithUnfinishedIssuesBlockedThenAllowedWithLeftover() {
        JiraVersion created = versionService.insertVersion(newVersion("v1.2.0"));
        Long versionId = created.getVersionId();
        // 3 个修复版本为该版本的 Issue：2 个未完成 + 1 个已完成
        exec("INSERT INTO jira_issue (issue_id, issue_no, project_id, issue_type_id, status_id, title,"
                + " fix_version_ids, del_flag) VALUES"
                + " (101, 'NRM-1', 1, 31, 11, '未完成一', '" + versionId + "', 0),"
                + " (102, 'NRM-2', 1, 31, 12, '未完成二', '" + versionId + "', 0),"
                + " (103, 'NRM-3', 1, 31, 13, '已完成', '" + versionId + "', 0)");

        // 场景 1：未选择"允许遗留" → 业务错误并列出未完成 Issue 编号
        BusinessException ex = assertThrows(BusinessException.class,
                () -> versionService.releaseVersion(versionId, false));
        assertTrue(ex.getMessage().contains("NRM-1"));
        assertTrue(ex.getMessage().contains("NRM-2"));
        assertFalse(ex.getMessage().contains("NRM-3"));
        assertEquals("UNRELEASED", queryValue("SELECT status FROM jira_version WHERE version_id = "
                + versionId));

        // 明确允许遗留 → 发布成功，状态与发布时间被记录
        versionService.releaseVersion(versionId, true);
        assertEquals("RELEASED", queryValue("SELECT status FROM jira_version WHERE version_id = "
                + versionId));
        assertNotNull(queryValue("SELECT released_at FROM jira_version WHERE version_id = " + versionId));
    }

    @Test
    void releaseBlockedWhenAllDoneIssuesMissingButEmptyVersionReleases() {
        JiraVersion created = versionService.insertVersion(newVersion("v1.1.0"));
        Long versionId = created.getVersionId();
        versionService.releaseVersion(versionId, false);
        assertEquals("RELEASED", queryValue("SELECT status FROM jira_version WHERE version_id = "
                + versionId));
    }

    // ==================== 发布后只读 ====================

    @Test
    void releasedVersionCannotBeEdited() {
        exec("INSERT INTO jira_version (version_id, project_id, name, status, del_flag) "
                + "VALUES (10, 1, 'v1.0.0', 'RELEASED', 0)");
        JiraVersion patch = new JiraVersion();
        patch.setVersionId(10L);
        patch.setDescription("尝试修改");
        BusinessException ex = assertThrows(BusinessException.class,
                () -> versionService.updateVersion(patch));
        assertTrue(ex.getMessage().contains("不可编辑"));
    }

    @Test
    void releasedVersionCannotGainNewFixIssueReference() {
        exec("INSERT INTO jira_version (version_id, project_id, name, status, del_flag) VALUES "
                + "(10, 1, 'v1.0.0', 'RELEASED', 0), (11, 1, 'v1.1.0', 'UNRELEASED', 0)");
        // 场景：版本已发布，用户将某 Issue 的修复版本设为该版本 → 业务错误"版本已发布"
        BusinessException ex = assertThrows(BusinessException.class,
                () -> versionService.assertVersionReferences(1L, "10", null, null));
        assertTrue(ex.getMessage().contains("已发布"));
        // 未发布版本可正常新增引用
        versionService.assertVersionReferences(1L, "11", null, null);
        // 存量引用（编辑前已关联）放行：编辑 Issue 保存不改该值不应被拒
        versionService.assertVersionReferences(1L, "10", null, "10");
        // 已发布版本仍可作为影响版本（线上缺陷受影响是常态）
        versionService.assertVersionReferences(1L, "11", "10", null);
    }

    @Test
    void archivedVersionRejectedAsReference() {
        exec("INSERT INTO jira_version (version_id, project_id, name, status, del_flag) "
                + "VALUES (10, 1, 'v1.0.0', 'ARCHIVED', 0)");
        BusinessException ex = assertThrows(BusinessException.class,
                () -> versionService.assertVersionReferences(1L, "10", null, null));
        assertTrue(ex.getMessage().contains("已归档"));
    }

    // ==================== 聚合统计（spec：未完成 2 / 已完成 1；2 修复 1 影响） ====================

    @Test
    void fixVersionAggregationStatShowsOpenAndDoneCounts() {
        exec("INSERT INTO jira_version (version_id, project_id, name, status, del_flag) "
                + "VALUES (1, 1, 'v1.2.0', 'UNRELEASED', 0)");
        // 3 个修复版本为 v1.2.0（1 个已完成），另有 1 个影响版本为 v1.2.0
        exec("INSERT INTO jira_issue (issue_id, issue_no, project_id, issue_type_id, status_id, title,"
                + " fix_version_ids, affected_version_ids, del_flag) VALUES"
                + " (101, 'NRM-1', 1, 31, 11, '待办一', '1', NULL, 0),"
                + " (102, 'NRM-2', 1, 31, 12, '进行中二', '1', NULL, 0),"
                + " (103, 'NRM-3', 1, 31, 13, '已完成三', '1', NULL, 0),"
                + " (104, 'NRM-4', 1, 32, 11, '受影响', NULL, '1', 0)");

        JiraVersion detail = versionService.selectVersionDetail(1L);
        assertEquals(3, detail.getIssueCount());
        assertEquals(1, detail.getDoneCount());
        assertEquals(2, detail.getOpenCount());
        assertEquals(1, detail.getAffectedCount());
        Map<String, Object> stat = detail.getFixStat();
        assertEquals(3, ((Number) stat.get("total")).intValue());
        assertEquals(1, ((Number) stat.get("TODO")).intValue());
        assertEquals(1, ((Number) stat.get("DOING")).intValue());
        assertEquals(1, ((Number) stat.get("DONE")).intValue());
        assertEquals(3, detail.getFixIssues().size());
    }

    // ==================== 归档隐藏 ====================

    @Test
    void archivedVersionHiddenFromListButVisibleWithFlag() {
        exec("INSERT INTO jira_version (version_id, project_id, name, status, del_flag) VALUES "
                + "(10, 1, 'v1.0.0', 'ARCHIVED', 0), (11, 1, 'v1.1.0', 'UNRELEASED', 0)");
        List<JiraVersion> rows = versionService.selectVersions(1L, false);
        assertEquals(1, rows.size());
        assertEquals("v1.1.0", rows.get(0).getName());
        // 含归档（历史数据可查）
        List<JiraVersion> all = versionService.selectVersions(1L, true);
        assertEquals(2, all.size());
    }

    @Test
    void archiveVersionMakesItHidden() {
        JiraVersion v = versionService.insertVersion(newVersion("v1.0.0"));
        versionService.archiveVersion(v.getVersionId());
        assertEquals("ARCHIVED", queryValue("SELECT status FROM jira_version WHERE version_id = "
                + v.getVersionId()));
        assertTrue(versionService.selectVersions(1L, false).isEmpty());
    }

    // ==================== 发布说明 ====================

    @Test
    void notesDraftGeneratedGroupedByTypeWithIssueNosAndTitles() {
        exec("INSERT INTO jira_version (version_id, project_id, name, status, release_date, del_flag) "
                + "VALUES (1, 1, 'v1.2.0', 'UNRELEASED', '2026-12-20', 0)");
        // 6 个已完成 Issue：3 故事 + 3 缺陷
        exec("INSERT INTO jira_issue (issue_id, issue_no, project_id, issue_type_id, status_id, title,"
                + " fix_version_ids, del_flag) VALUES"
                + " (101, 'NRM-1', 1, 31, 13, '登录页改版', '1', 0),"
                + " (102, 'NRM-2', 1, 31, 13, '标签筛选', '1', 0),"
                + " (103, 'NRM-3', 1, 31, 13, '导出报表', '1', 0),"
                + " (104, 'NRM-4', 1, 32, 13, '登录 500', '1', 0),"
                + " (105, 'NRM-5', 1, 32, 13, '导出乱码', '1', 0),"
                + " (106, 'NRM-6', 1, 32, 13, '图片缺失', '1', 0)");

        JiraVersion version = versionService.generateNotes(1L);
        String notes = version.getNotesMd();
        assertTrue(notes.contains("# v1.2.0 发布说明"));
        assertTrue(notes.contains("## 故事"));
        assertTrue(notes.contains("## 缺陷"));
        assertTrue(notes.contains("- NRM-1 登录页改版"));
        assertTrue(notes.contains("- NRM-6 图片缺失"));
        // 类型分组：故事组内不含缺陷标题
        String storySection = notes.substring(notes.indexOf("## 故事"), notes.indexOf("## 缺陷"));
        assertFalse(storySection.contains("登录 500"));
    }

    @Test
    void notesEditableBeforeReleaseAndReadOnlySnapshotAfter() {
        JiraVersion v = versionService.insertVersion(newVersion("v1.2.0"));
        // 编辑保存
        versionService.updateNotes(v.getVersionId(), "## 手写说明\n- NRM-1 登录页改版\n");
        assertTrue(queryValue("SELECT notes_md FROM jira_version WHERE version_id = "
                + v.getVersionId()).startsWith("## 手写说明"));

        // 发布（无关联 Issue，直接成功）→ 说明固定为只读快照
        versionService.releaseVersion(v.getVersionId(), false);
        BusinessException saveEx = assertThrows(BusinessException.class,
                () -> versionService.updateNotes(v.getVersionId(), "改内容"));
        assertTrue(saveEx.getMessage().contains("只读"));
        BusinessException genEx = assertThrows(BusinessException.class,
                () -> versionService.generateNotes(v.getVersionId()));
        assertTrue(genEx.getMessage().contains("只读"));
        // 快照未被改动
        assertTrue(queryValue("SELECT notes_md FROM jira_version WHERE version_id = "
                + v.getVersionId()).startsWith("## 手写说明"));
    }

    @Test
    void releaseWithBlankNotesAutoGeneratesSnapshot() {
        JiraVersion v = versionService.insertVersion(newVersion("v1.1.0"));
        exec("INSERT INTO jira_issue (issue_id, issue_no, project_id, issue_type_id, status_id, title,"
                + " fix_version_ids, del_flag) VALUES (101, 'NRM-1', 1, 31, 13, '登录页改版', '"
                + v.getVersionId() + "', 0)");
        versionService.releaseVersion(v.getVersionId(), false);
        String notes = queryValue("SELECT notes_md FROM jira_version WHERE version_id = " + v.getVersionId());
        assertNotNull(notes);
        assertTrue(notes.contains("## 故事"));
        assertTrue(notes.contains("- NRM-1 登录页改版"));
    }

    // ==================== 路线图时间线 ====================

    @Test
    void roadmapMarksOverdueAndExcludesNoDateIssues() {
        String yesterday = LocalDate.now().minusDays(1).toString();
        String nextWeek = LocalDate.now().plusDays(7).toString();
        exec("INSERT INTO jira_epic (epic_id, project_id, name, color, del_flag) VALUES (51, 1, 'Epic A', '#409eff', 0)");
        // NRM-3 截止日期为昨天且未完成 → 逾期标红；NRM-4 无任何日期 → 不出现；NRM-5 有日期正常
        exec("INSERT INTO jira_issue (issue_id, issue_no, project_id, issue_type_id, status_id, title,"
                + " assignee_id, assignee_name, epic_id, start_date, due_date, del_flag) VALUES"
                + " (103, 'NRM-3', 1, 31, 12, '逾期任务', 2, '张伟', 51, NULL, '" + yesterday + "', 0),"
                + " (104, 'NRM-4', 1, 31, 11, '无日期任务', 2, '张伟', 51, NULL, NULL, 0),"
                + " (105, 'NRM-5', 1, 31, 11, '正常任务', 2, '张伟', 51, '" + LocalDate.now() + "', '" + nextWeek + "', 0)");
        exec("INSERT INTO jira_version (version_id, project_id, name, status, del_flag) VALUES "
                + "(10, 1, 'v1.0.0', 'ARCHIVED', 0), (11, 1, 'v1.1.0', 'UNRELEASED', 0)");

        Map<String, Object> data = versionService.selectRoadmap(1L, null);
        @SuppressWarnings("unchecked")
        List<JiraIssue> issues = (List<JiraIssue>) data.get("issues");
        assertEquals(2, issues.size());
        JiraIssue nrm3 = issues.stream().filter(i -> "NRM-3".equals(i.getIssueNo())).findFirst().orElseThrow();
        JiraIssue nrm5 = issues.stream().filter(i -> "NRM-5".equals(i.getIssueNo())).findFirst().orElseThrow();
        assertTrue(nrm3.getOverdue());
        assertFalse(nrm5.getOverdue());
        assertTrue(issues.stream().noneMatch(i -> "NRM-4".equals(i.getIssueNo())));

        // 归档版本在路线图隐藏
        @SuppressWarnings("unchecked")
        List<JiraVersion> versions = (List<JiraVersion>) data.get("versions");
        assertEquals(1, versions.size());
        assertEquals("v1.1.0", versions.get(0).getName());
        assertEquals(1, ((List<?>) data.get("epics")).size());
    }

    @Test
    void roadmapAssigneeSwimlaneFiltersByAssignee() {
        String nextWeek = LocalDate.now().plusDays(7).toString();
        exec("INSERT INTO jira_issue (issue_id, issue_no, project_id, issue_type_id, status_id, title,"
                + " assignee_id, start_date, due_date, del_flag) VALUES"
                + " (101, 'NRM-1', 1, 31, 11, '张伟的任务', 2, NULL, '" + nextWeek + "', 0),"
                + " (102, 'NRM-2', 1, 31, 11, '李四的任务', 3, NULL, '" + nextWeek + "', 0)");
        Map<String, Object> data = versionService.selectRoadmap(1L, 3L);
        @SuppressWarnings("unchecked")
        List<JiraIssue> issues = (List<JiraIssue>) data.get("issues");
        assertEquals(1, issues.size());
        assertEquals("NRM-2", issues.get(0).getIssueNo());
    }

    @Test
    void roadmapDueDateChangeReflectsImmediately() {
        // spec：修改日期即时反映 —— 无独立排期表，条带位置随 start/due 实时计算
        String yesterday = LocalDate.now().minusDays(1).toString();
        exec("INSERT INTO jira_issue (issue_id, issue_no, project_id, issue_type_id, status_id, title,"
                + " due_date, del_flag) VALUES (103, 'NRM-3', 1, 31, 11, '任务', '" + yesterday + "', 0)");
        assertTrue(((JiraIssue) ((List<?>) versionService.selectRoadmap(1L, null).get("issues"))
                .get(0)).getOverdue());
        // 截止日期延后一周 → 不再逾期（无独立排期表，实时重算）
        exec("UPDATE jira_issue SET due_date = '" + LocalDate.now().plusDays(7) + "' WHERE issue_id = 103");
        session.clearCache();
        assertFalse(((JiraIssue) ((List<?>) versionService.selectRoadmap(1L, null).get("issues"))
                .get(0)).getOverdue());
    }
}
