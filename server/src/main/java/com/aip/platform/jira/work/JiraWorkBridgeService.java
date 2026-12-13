package com.aip.platform.jira.work;

import cn.hutool.core.util.StrUtil;
import com.aip.platform.common.BusinessException;
import com.aip.platform.jira.JiraConstants;
import com.aip.platform.jira.automation.JiraChangeHistoryService;
import com.aip.platform.jira.entity.JiraIssue;
import com.aip.platform.jira.entity.JiraProject;
import com.aip.platform.jira.mapper.JiraIssueMapper;
import com.aip.platform.jira.service.IJiraProjectService;
import com.aip.platform.work.entity.WorkTask;
import com.aip.platform.work.mapper.WorkTaskMapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * JIRA ↔ work 桥接服务（spec work-integration，任务组 9.3）
 *
 * <p>Issue 可选关联一个既有工作任务（work_task）：单向引用、不同步字段或状态、
 * 一个 Issue 同时最多关联一个；关联后详情页展示任务摘要（标题/状态/负责人）。
 * work 模块零侵入：仅读取 WorkTaskMapper，不修改任何 work 代码。</p>
 */
@Service
@RequiredArgsConstructor
public class JiraWorkBridgeService {

    private final JiraIssueMapper issueMapper;
    private final WorkTaskMapper workTaskMapper;
    private final IJiraProjectService projectService;
    private final JiraChangeHistoryService historyService;

    /**
     * 关联工作任务（单关联上限：已关联第二个任务返回业务错误）
     *
     * @param issueId Issue ID
     * @param taskId  work_task ID
     */
    @Transactional(rollbackFor = Exception.class)
    public void linkTask(Long issueId, Long taskId) {
        if (issueId == null) {
            throw new BusinessException("Issue ID 不能为空");
        }
        if (taskId == null) {
            throw new BusinessException("工作任务ID不能为空");
        }
        JiraIssue issue = requireIssue(issueId);
        JiraProject project = projectService.requireProject(issue.getProjectId());
        if (JiraConstants.PROJECT_ARCHIVED.equals(project.getStatus())) {
            throw new BusinessException("项目已归档，无法关联工作任务");
        }
        projectService.assertIssueWritable(issue.getProjectId());

        WorkTask task = workTaskMapper.selectById(taskId);
        if (task == null) {
            throw new BusinessException("工作任务不存在或已被删除");
        }
        if (issue.getWorkTaskId() != null) {
            if (issue.getWorkTaskId().equals(taskId)) {
                return;
            }
            throw new BusinessException("每个 Issue 只能关联一个工作任务");
        }

        JiraIssue patch = new JiraIssue();
        patch.setIssueId(issueId);
        patch.setWorkTaskId(taskId);
        issueMapper.updateById(patch);

        historyService.recordManualChange(issueId, "关联任务", null,
                StrUtil.blankToDefault(task.getTaskTitle(), String.valueOf(taskId)),
                JiraConstants.SOURCE_LIST);
    }

    /**
     * 解除关联（置空 work_task_id，不动 work_task 本身）
     *
     * @param issueId Issue ID
     */
    @Transactional(rollbackFor = Exception.class)
    public void unlinkTask(Long issueId) {
        if (issueId == null) {
            throw new BusinessException("Issue ID 不能为空");
        }
        JiraIssue issue = requireIssue(issueId);
        if (issue.getWorkTaskId() == null) {
            return;
        }
        projectService.assertIssueWritable(issue.getProjectId());
        // updateById 忽略 null 字段，解绑需显式置空
        issueMapper.update(null, new LambdaUpdateWrapper<JiraIssue>()
                .eq(JiraIssue::getIssueId, issueId)
                .set(JiraIssue::getWorkTaskId, null));
        historyService.recordManualChange(issueId, "关联任务",
                StrUtil.blankToDefault(taskTitle(issue.getWorkTaskId()),
                        String.valueOf(issue.getWorkTaskId())),
                null, JiraConstants.SOURCE_LIST);
    }

    /**
     * 回填 Issue 详情的关联任务摘要（标题/状态/负责人；任务被删除时视为未关联展示）
     *
     * @param issue Issue（含 workTaskId）
     */
    public void fillTaskSummary(JiraIssue issue) {
        if (issue == null || issue.getWorkTaskId() == null) {
            return;
        }
        WorkTask task = workTaskMapper.selectById(issue.getWorkTaskId());
        if (task == null) {
            return;
        }
        issue.setWorkTaskTitle(task.getTaskTitle());
        issue.setWorkTaskStatus(task.getStatus());
        issue.setWorkTaskAssignee(task.getAssigneeName());
        issue.setWorkTaskProgress(task.getProgress());
    }

    private String taskTitle(Long taskId) {
        WorkTask task = workTaskMapper.selectById(taskId);
        return task == null ? null : task.getTaskTitle();
    }

    private JiraIssue requireIssue(Long issueId) {
        JiraIssue issue = issueMapper.selectById(issueId);
        if (issue == null) {
            throw new BusinessException("Issue 不存在或已被删除");
        }
        return issue;
    }
}
