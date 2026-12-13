package com.aip.platform.jira.service.impl;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import com.aip.platform.common.BusinessException;
import com.aip.platform.common.SecurityUtils;
import com.aip.platform.jira.JiraConstants;
import com.aip.platform.jira.entity.JiraIssue;
import com.aip.platform.jira.entity.JiraProject;
import com.aip.platform.jira.entity.JiraSprint;
import com.aip.platform.jira.automation.JiraChangeHistoryService;
import com.aip.platform.jira.mapper.JiraIssueMapper;
import com.aip.platform.jira.mapper.JiraSprintMapper;
import com.aip.platform.jira.notify.JiraNotifyService;
import com.aip.platform.jira.service.IJiraProjectService;
import com.aip.platform.jira.service.IJiraSprintService;
import com.aip.platform.jira.util.JiraRanks;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * JIRA Sprint 业务实现（生命周期 / 规划 / Backlog 排序）
 *
 * <p>Sprint 成员变更（规划移入移出、关闭/删除时的批量迁移）写变更历史「Sprint」留痕，
 * 供已关闭 Sprint 的燃尽图按关闭时刻回放口径（spec：Sprint 关闭后图固定不变）。</p>
 */
@Service
@RequiredArgsConstructor
public class JiraSprintServiceImpl implements IJiraSprintService {

    private final JiraSprintMapper sprintMapper;
    private final JiraIssueMapper issueMapper;
    private final IJiraProjectService projectService;
    private final JiraNotifyService notifyService;
    private final JiraChangeHistoryService historyService;

    @Override
    public List<JiraSprint> selectSprints(Long projectId) {
        if (projectId == null) {
            throw new BusinessException("项目ID不能为空");
        }
        projectService.assertProjectVisible(projectId);
        return sprintMapper.selectSprintList(projectId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public JiraSprint insertSprint(JiraSprint sprint) {
        if (sprint == null || sprint.getProjectId() == null) {
            throw new BusinessException("所属项目不能为空");
        }
        if (StrUtil.isBlank(sprint.getName())) {
            throw new BusinessException("Sprint 名称不能为空");
        }
        JiraProject project = projectService.requireProject(sprint.getProjectId());
        if (JiraConstants.PROJECT_ARCHIVED.equals(project.getStatus())) {
            throw new BusinessException("项目已归档，无法创建 Sprint");
        }
        assertDates(sprint.getStartDate(), sprint.getEndDate());
        sprint.setSprintId(null);
        sprint.setStatus(JiraConstants.SPRINT_PLANNED);
        sprint.setClosedAt(null);
        sprintMapper.insert(sprint);
        return sprint;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int updateSprint(JiraSprint sprint) {
        if (sprint == null || sprint.getSprintId() == null) {
            throw new BusinessException("Sprint ID 不能为空");
        }
        JiraSprint db = requireSprint(sprint.getSprintId());
        if (JiraConstants.SPRINT_CLOSED.equals(db.getStatus())) {
            throw new BusinessException("已关闭的 Sprint 不可修改");
        }
        projectService.assertIssueWritable(db.getProjectId());
        if (StrUtil.isNotBlank(sprint.getName())) {
            if (sprint.getName().trim().isEmpty()) {
                throw new BusinessException("Sprint 名称不能为空");
            }
        }
        LocalDate start = sprint.getStartDate() != null ? sprint.getStartDate() : db.getStartDate();
        LocalDate end = sprint.getEndDate() != null ? sprint.getEndDate() : db.getEndDate();
        assertDates(start, end);
        sprint.setProjectId(null);
        sprint.setStatus(null);
        sprint.setClosedAt(null);
        return sprintMapper.updateById(sprint);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int deleteSprint(Long sprintId) {
        JiraSprint sprint = requireSprint(sprintId);
        if (!JiraConstants.SPRINT_PLANNED.equals(sprint.getStatus())) {
            throw new BusinessException("仅未启动的 Sprint 可删除");
        }
        projectService.assertIssueWritable(sprint.getProjectId());
        // Sprint 内 Issue 移回 Backlog（尾部追加）
        moveIssuesToBacklog(issueMapper.selectSprintIssuesAll(sprintId));
        return sprintMapper.deleteById(sprintId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int startSprint(Long sprintId) {
        JiraSprint sprint = requireSprint(sprintId);
        if (JiraConstants.SPRINT_CLOSED.equals(sprint.getStatus())) {
            throw new BusinessException("已关闭的 Sprint 不可启动");
        }
        if (JiraConstants.SPRINT_ACTIVE.equals(sprint.getStatus())) {
            throw new BusinessException("该 Sprint 已在进行中");
        }
        // 启动必须已设置起止日期
        if (sprint.getStartDate() == null || sprint.getEndDate() == null) {
            throw new BusinessException("请先设置起止日期");
        }
        assertDates(sprint.getStartDate(), sprint.getEndDate());
        // 单活跃 Sprint 约束
        JiraSprint active = sprintMapper.selectActiveSprint(sprint.getProjectId());
        if (active != null) {
            throw new BusinessException("已有进行中的 Sprint");
        }
        projectService.assertIssueWritable(sprint.getProjectId());

        JiraSprint patch = new JiraSprint();
        patch.setSprintId(sprintId);
        patch.setStatus(JiraConstants.SPRINT_ACTIVE);
        int rows = sprintMapper.updateById(patch);

        // Sprint 事件批量通知（聚合一条，batch_ids 列出涉及编号）
        notifyService.notifyBatch(issueMapper.selectSprintIssuesAll(sprintId),
                JiraConstants.EVENT_SPRINT, JiraConstants.SPRINT_PLANNED, JiraConstants.SPRINT_ACTIVE);
        return rows;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int closeSprint(Long sprintId, String moveTo) {
        JiraSprint sprint = requireSprint(sprintId);
        if (JiraConstants.SPRINT_CLOSED.equals(sprint.getStatus())) {
            throw new BusinessException("Sprint 已关闭");
        }
        projectService.assertIssueWritable(sprint.getProjectId());

        // 未完成 Issue 处理：移回 Backlog 或移入指定 Sprint（spec：关闭时必须处理）
        List<JiraIssue> unfinished = issueMapper.selectSprintIssuesNotDone(sprintId);
        List<JiraIssue> moved = new ArrayList<>(unfinished);
        JiraSprint target = null;
        if (!CollUtil.isEmpty(unfinished)) {
            if (StrUtil.isBlank(moveTo) || "BACKLOG".equalsIgnoreCase(moveTo.trim())) {
                moveIssuesToBacklog(unfinished);
            } else {
                target = resolveMoveTarget(moveTo.trim(), sprint);
                moveIssuesToSprint(unfinished, target);
            }
        }

        JiraSprint patch = new JiraSprint();
        patch.setSprintId(sprintId);
        patch.setStatus(JiraConstants.SPRINT_CLOSED);
        patch.setClosedAt(LocalDateTime.now());
        int rows = sprintMapper.updateById(patch);

        // Sprint 事件批量通知（含被移出处理的 Issue）
        if (target == null) {
            notifyService.notifyBatch(moved, JiraConstants.EVENT_SPRINT,
                    JiraConstants.SPRINT_ACTIVE, JiraConstants.SPRINT_CLOSED);
        } else {
            List<JiraIssue> all = issueMapper.selectSprintIssuesAll(sprintId);
            java.util.Set<Long> ids = new java.util.HashSet<>();
            for (JiraIssue i : all) {
                ids.add(i.getIssueId());
            }
            for (JiraIssue i : moved) {
                if (ids.add(i.getIssueId())) {
                    all.add(i);
                }
            }
            notifyService.notifyBatch(all, JiraConstants.EVENT_SPRINT,
                    JiraConstants.SPRINT_ACTIVE, JiraConstants.SPRINT_CLOSED);
        }
        return rows;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int planIssues(Long sprintId, List<Long> issueIds, boolean add) {
        JiraSprint sprint = requireSprint(sprintId);
        if (JiraConstants.SPRINT_CLOSED.equals(sprint.getStatus())) {
            throw new BusinessException("已关闭的 Sprint 不可变更 Issue 集合");
        }
        projectService.assertIssueWritable(sprint.getProjectId());
        if (CollUtil.isEmpty(issueIds)) {
            throw new BusinessException("请选择要移入/移出的 Issue");
        }
        int n = 0;
        for (Long issueId : issueIds) {
            JiraIssue issue = requireIssue(issueId);
            if (!issue.getProjectId().equals(sprint.getProjectId())) {
                throw new BusinessException("Issue 与 Sprint 不属于同一项目");
            }
            if (add) {
                // 源 Sprint 已关闭则不可变更其集合
                if (issue.getSprintId() != null) {
                    JiraSprint source = requireSprint(issue.getSprintId());
                    if (JiraConstants.SPRINT_CLOSED.equals(source.getStatus())) {
                        throw new BusinessException("已关闭的 Sprint 不可变更 Issue 集合");
                    }
                }
                appendToSprint(issue, sprintId);
            } else {
                if (!sprintId.equals(issue.getSprintId())) {
                    throw new BusinessException("Issue 不在该 Sprint 内");
                }
                // 进行中 Sprint 移出需 jira:sprint:edit 权限（spec Sprint 规划）
                if (JiraConstants.SPRINT_ACTIVE.equals(sprint.getStatus())
                        && !SecurityUtils.hasPermission("jira:sprint:edit")) {
                    throw new BusinessException("进行中的 Sprint 移出 Issue 需要 Sprint 编辑权限");
                }
                appendToBacklog(issue);
            }
            n++;
        }
        return n;
    }

    @Override
    public List<JiraIssue> selectBacklog(Long projectId) {
        if (projectId == null) {
            throw new BusinessException("项目ID不能为空");
        }
        projectService.assertProjectVisible(projectId);
        return issueMapper.selectBacklogByRank(projectId,
                SecurityUtils.isSuperAdmin(), SecurityUtils.getUserId());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int reorderBacklog(Long issueId, Long prevIssueId, Long nextIssueId) {
        JiraIssue issue = requireIssue(issueId);
        projectService.assertIssueWritable(issue.getProjectId());
        if (issue.getSprintId() != null) {
            throw new BusinessException("该 Issue 不在 Backlog 中");
        }

        List<JiraIssue> backlog = issueMapper.selectBacklogByRank(issue.getProjectId(),
                SecurityUtils.isSuperAdmin(), SecurityUtils.getUserId());
        // 计算落点相邻关系时被移动卡不在段内
        List<Long> ids = new ArrayList<>();
        Map<Long, Double> ranks = new LinkedHashMap<>();
        for (JiraIssue row : backlog) {
            if (row.getIssueId().equals(issueId)) {
                continue;
            }
            ids.add(row.getIssueId());
            ranks.put(row.getIssueId(), row.getBacklogRank());
        }
        JiraRanks.RankResult result = JiraRanks.resolve(ids, ranks, prevIssueId, nextIssueId);
        persistBacklogRanks(result.rebalanced());
        return updateBacklogRank(issueId, result.newRank());
    }

    @Override
    public JiraSprint requireSprint(Long sprintId) {
        if (sprintId == null) {
            throw new BusinessException("Sprint ID 不能为空");
        }
        JiraSprint sprint = sprintMapper.selectById(sprintId);
        if (sprint == null) {
            throw new BusinessException("Sprint 不存在或已被删除");
        }
        return sprint;
    }

    // ==================== 私有辅助 ====================

    /** 起止校验：两者齐全时 end >= start */
    private static void assertDates(LocalDate start, LocalDate end) {
        if (start != null && end != null && end.isBefore(start)) {
            throw new BusinessException("结束日期不能早于开始日期");
        }
    }

    /** 关闭 Sprint 的移入目标解析（同项目且未关闭） */
    private JiraSprint resolveMoveTarget(String moveTo, JiraSprint closed) {
        Long targetId;
        try {
            targetId = Long.valueOf(moveTo);
        } catch (NumberFormatException e) {
            throw new BusinessException("未完成 Issue 的去向无效（BACKLOG 或指定 Sprint）");
        }
        JiraSprint target = requireSprint(targetId);
        if (!target.getProjectId().equals(closed.getProjectId())) {
            throw new BusinessException("目标 Sprint 与当前 Sprint 不属于同一项目");
        }
        if (JiraConstants.SPRINT_CLOSED.equals(target.getStatus())) {
            throw new BusinessException("已关闭的 Sprint 不可变更 Issue 集合");
        }
        if (targetId.equals(closed.getSprintId())) {
            throw new BusinessException("目标 Sprint 不能是正在关闭的 Sprint");
        }
        return target;
    }

    /** Issue 存在性校验（数据权限内） */
    private JiraIssue requireIssue(Long issueId) {
        if (issueId == null) {
            throw new BusinessException("Issue ID 不能为空");
        }
        JiraIssue q = new JiraIssue();
        q.setIssueId(issueId);
        List<JiraIssue> rows = issueMapper.selectIssueList(q,
                SecurityUtils.isSuperAdmin(), SecurityUtils.getUserId());
        if (rows.isEmpty()) {
            throw new BusinessException("Issue 不存在或已被删除");
        }
        return rows.get(0);
    }

    /** 移入 Sprint：sprint_id 变更 + sprint_rank 尾部追加 + 「Sprint」留痕 */
    private void appendToSprint(JiraIssue issue, Long sprintId) {
        Double max = issueMapper.selectMaxSprintRank(sprintId);
        JiraIssue patch = new JiraIssue();
        patch.setIssueId(issue.getIssueId());
        patch.setSprintId(sprintId);
        patch.setSprintRank((max == null ? 0 : max) + JiraRanks.gap(1));
        issueMapper.updateById(patch);
        recordSprintChange(issue, sprintName(issue.getSprintId()), sprintName(sprintId));
    }

    /** 移回 Backlog：sprint_id 置空 + backlog_rank 尾部追加 + 「Sprint」留痕 */
    private void appendToBacklog(JiraIssue issue) {
        Double max = issueMapper.selectMaxBacklogRank(issue.getProjectId());
        JiraIssue patch = new JiraIssue();
        patch.setIssueId(issue.getIssueId());
        // 注意：MyBatis-Plus updateById 不更新 null 字段，清空 sprint_id 需 UpdateWrapper
        issueMapper.update(null, new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<JiraIssue>()
                .eq(JiraIssue::getIssueId, issue.getIssueId())
                .set(JiraIssue::getSprintId, null)
                .set(JiraIssue::getBacklogRank, (max == null ? 0 : max) + JiraRanks.gap(1)));
        recordSprintChange(issue, sprintName(issue.getSprintId()), "Backlog");
    }

    /** 批量移回 Backlog（关闭/删除 Sprint） */
    private void moveIssuesToBacklog(List<JiraIssue> issues) {
        if (CollUtil.isEmpty(issues)) {
            return;
        }
        Double max = issueMapper.selectMaxBacklogRank(issues.get(0).getProjectId());
        double next = (max == null ? 0 : max) + JiraRanks.gap(1);
        for (JiraIssue issue : issues) {
            issueMapper.update(null, new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<JiraIssue>()
                    .eq(JiraIssue::getIssueId, issue.getIssueId())
                    .set(JiraIssue::getSprintId, null)
                    .set(JiraIssue::getBacklogRank, next));
            next += JiraRanks.gap(1);
            recordSprintChange(issue, sprintName(issue.getSprintId()), "Backlog");
        }
    }

    /** 批量移入指定 Sprint（尾部追加） */
    private void moveIssuesToSprint(List<JiraIssue> issues, JiraSprint target) {
        Double max = issueMapper.selectMaxSprintRank(target.getSprintId());
        double next = (max == null ? 0 : max) + JiraRanks.gap(1);
        for (JiraIssue issue : issues) {
            JiraIssue patch = new JiraIssue();
            patch.setIssueId(issue.getIssueId());
            patch.setSprintId(target.getSprintId());
            patch.setSprintRank(next);
            issueMapper.updateById(patch);
            next += JiraRanks.gap(1);
            recordSprintChange(issue, sprintName(issue.getSprintId()), target.getName());
        }
    }

    /** Sprint 成员变更留痕（oldValue/newValue 为 Sprint 名称；Backlog 表示未进迭代） */
    private void recordSprintChange(JiraIssue issue, String oldName, String newName) {
        try {
            historyService.recordManualChange(issue.getIssueId(), "Sprint",
                    oldName, newName, JiraConstants.SOURCE_LIST);
        } catch (Exception ignored) {
            // 留痕失败不影响规划/关闭本身
        }
    }

    /** Sprint 名称（可空的 sprintId → null） */
    private String sprintName(Long sprintId) {
        if (sprintId == null) {
            return null;
        }
        JiraSprint sprint = sprintMapper.selectById(sprintId);
        return sprint == null ? String.valueOf(sprintId) : sprint.getName();
    }

    /** 整段重整结果持久化 */
    private void persistBacklogRanks(Map<Long, Double> rebalanced) {
        for (Map.Entry<Long, Double> e : rebalanced.entrySet()) {
            updateBacklogRank(e.getKey(), e.getValue());
        }
    }

    private int updateBacklogRank(Long issueId, double rank) {
        JiraIssue patch = new JiraIssue();
        patch.setIssueId(issueId);
        patch.setBacklogRank(rank);
        return issueMapper.updateById(patch);
    }
}
