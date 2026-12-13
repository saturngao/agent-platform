package com.aip.platform.pm.service.impl;

import com.aip.platform.common.BusinessException;
import com.aip.platform.common.SecurityUtils;
import com.aip.platform.pm.dto.SprintCreateDTO;
import com.aip.platform.pm.entity.PmIssue;
import com.aip.platform.pm.entity.PmProject;
import com.aip.platform.pm.entity.PmProjectMember;
import com.aip.platform.pm.entity.PmSprint;
import com.aip.platform.pm.mapper.PmIssueMapper;
import com.aip.platform.pm.mapper.PmProjectMapper;
import com.aip.platform.pm.mapper.PmProjectMemberMapper;
import com.aip.platform.pm.mapper.PmSprintMapper;
import com.aip.platform.pm.service.ISprintService;
import com.aip.platform.pm.util.SprintCompletionPolicy;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Sprint 服务实现
 */
@Service
@RequiredArgsConstructor
public class SprintServiceImpl extends ServiceImpl<PmSprintMapper, PmSprint> implements ISprintService {

    private static final Set<String> MEMBER_ROLES = Set.of("OWNER", "ADMIN", "MEMBER");

    private final PmIssueMapper issueMapper;

    private final PmProjectMapper projectMapper;

    private final PmProjectMemberMapper memberMapper;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long createSprint(SprintCreateDTO dto) {
        if (dto == null || dto.getProjectId() == null || dto.getSprintName() == null
                || dto.getSprintName().trim().isEmpty()) {
            throw new BusinessException("项目ID和Sprint名称不能为空");
        }
        requireProject(dto.getProjectId());
        requireMember(dto.getProjectId());
        SprintCompletionPolicy.validateDates(dto.getStartDate(), dto.getEndDate());

        PmSprint sprint = new PmSprint();
        sprint.setProjectId(dto.getProjectId());
        sprint.setSprintName(dto.getSprintName().trim());
        sprint.setStartDate(dto.getStartDate());
        sprint.setEndDate(dto.getEndDate());
        sprint.setStatus("PLANNED");
        sprint.setDelFlag(0);
        sprint.setCreateBy(SecurityUtils.getUsername());
        baseMapper.insert(sprint);
        return sprint.getSprintId();
    }

    @Override
    public List<PmSprint> listSprints(Long projectId) {
        LambdaQueryWrapper<PmSprint> wrapper = new LambdaQueryWrapper<PmSprint>()
                .eq(PmSprint::getDelFlag, 0);
        if (projectId != null) {
            requireProject(projectId);
            requireMember(projectId);
            wrapper.eq(PmSprint::getProjectId, projectId);
        } else if (!SecurityUtils.isSuperAdmin()) {
            List<Long> projectIds = myProjectIds();
            if (projectIds.isEmpty()) {
                return Collections.emptyList();
            }
            wrapper.in(PmSprint::getProjectId, projectIds);
        }
        return baseMapper.selectList(wrapper);
    }

    @Override
    public PmSprint getSprint(Long sprintId) {
        PmSprint sprint = requireSprint(sprintId);
        requireMember(sprint.getProjectId());
        return sprint;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void startSprint(Long sprintId) {
        PmSprint sprint = requireSprint(sprintId);
        requireMember(sprint.getProjectId());
        SprintCompletionPolicy.validateTransition(sprint.getStatus(), "ACTIVE");
        updateStatus(sprintId, "ACTIVE");
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void completeSprint(Long sprintId) {
        PmSprint sprint = requireSprint(sprintId);
        requireMember(sprint.getProjectId());
        SprintCompletionPolicy.validateTransition(sprint.getStatus(), "COMPLETED");

        List<PmIssue> issues = issueMapper.selectList(new LambdaQueryWrapper<PmIssue>()
                .eq(PmIssue::getSprintId, sprintId)
                .eq(PmIssue::getDelFlag, 0));
        List<PmIssue> unfinished = SprintCompletionPolicy.applyCompletion(issues);
        for (PmIssue issue : unfinished) {
            issueMapper.update(null, new LambdaUpdateWrapper<PmIssue>()
                    .eq(PmIssue::getIssueId, issue.getIssueId())
                    .set(PmIssue::getSprintId, null));
        }
        updateStatus(sprintId, "COMPLETED");
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void addIssue(Long sprintId, Long issueId) {
        if (sprintId == null || issueId == null) {
            throw new BusinessException("SprintID和议题ID不能为空");
        }
        PmSprint sprint = requireSprint(sprintId);
        requireMember(sprint.getProjectId());
        if ("COMPLETED".equals(sprint.getStatus())) {
            throw new BusinessException("已完成的Sprint不能加入议题");
        }
        PmIssue issue = requireIssue(issueId);
        if (!sprint.getProjectId().equals(issue.getProjectId())) {
            throw new BusinessException("议题不属于该Sprint所在项目");
        }
        issueMapper.update(null, new LambdaUpdateWrapper<PmIssue>()
                .eq(PmIssue::getIssueId, issueId)
                .set(PmIssue::getSprintId, sprintId));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void removeIssue(Long issueId) {
        PmIssue issue = requireIssue(issueId);
        requireMember(issue.getProjectId());
        issueMapper.update(null, new LambdaUpdateWrapper<PmIssue>()
                .eq(PmIssue::getIssueId, issueId)
                .set(PmIssue::getSprintId, null));
    }

    private void updateStatus(Long sprintId, String status) {
        PmSprint sprint = new PmSprint();
        sprint.setSprintId(sprintId);
        sprint.setStatus(status);
        sprint.setUpdateBy(SecurityUtils.getUsername());
        baseMapper.updateById(sprint);
    }

    private PmSprint requireSprint(Long sprintId) {
        if (sprintId == null) {
            throw new BusinessException("SprintID不能为空");
        }
        PmSprint sprint = baseMapper.selectById(sprintId);
        if (sprint == null || (sprint.getDelFlag() != null && sprint.getDelFlag() == 2)) {
            throw new BusinessException("Sprint不存在或已被删除");
        }
        return sprint;
    }

    private PmIssue requireIssue(Long issueId) {
        PmIssue issue = issueMapper.selectById(issueId);
        if (issue == null || (issue.getDelFlag() != null && issue.getDelFlag() == 2)) {
            throw new BusinessException("议题不存在或已被删除");
        }
        return issue;
    }

    private PmProject requireProject(Long projectId) {
        PmProject project = projectMapper.selectById(projectId);
        if (project == null || (project.getDelFlag() != null && project.getDelFlag() == 2)) {
            throw new BusinessException("项目不存在或已被删除");
        }
        return project;
    }

    private List<Long> myProjectIds() {
        Long userId = SecurityUtils.getUserId();
        if (userId == null) {
            return Collections.emptyList();
        }
        List<PmProjectMember> memberships = memberMapper.selectList(new LambdaQueryWrapper<PmProjectMember>()
                .eq(PmProjectMember::getUserId, userId)
                .eq(PmProjectMember::getDelFlag, 0));
        if (memberships == null || memberships.isEmpty()) {
            return Collections.emptyList();
        }
        return memberships.stream()
                .map(PmProjectMember::getProjectId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
    }

    private void requireMember(Long projectId) {
        if (SecurityUtils.isSuperAdmin()) {
            return;
        }
        PmProjectMember member = memberMapper.selectOne(new LambdaQueryWrapper<PmProjectMember>()
                .eq(PmProjectMember::getProjectId, projectId)
                .eq(PmProjectMember::getUserId, SecurityUtils.getUserId())
                .eq(PmProjectMember::getDelFlag, 0));
        if (member == null || !MEMBER_ROLES.contains(member.getRole())) {
            throw new BusinessException("项目不存在或无权访问");
        }
    }
}
