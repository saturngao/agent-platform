package com.aip.platform.pm.service.impl;

import com.aip.platform.common.BusinessException;
import com.aip.platform.common.SecurityUtils;
import com.aip.platform.pm.dto.BacklogReorderDTO;
import com.aip.platform.pm.dto.IssueCreateDTO;
import com.aip.platform.pm.dto.IssueQueryDTO;
import com.aip.platform.pm.dto.IssueUpdateDTO;
import com.aip.platform.pm.entity.PmIssue;
import com.aip.platform.pm.entity.PmProject;
import com.aip.platform.pm.entity.PmProjectMember;
import com.aip.platform.pm.mapper.PmIssueMapper;
import com.aip.platform.pm.mapper.PmProjectMapper;
import com.aip.platform.pm.mapper.PmProjectMemberMapper;
import com.aip.platform.pm.service.IIssueService;
import com.aip.platform.pm.util.BacklogOrderApplier;
import com.aip.platform.pm.util.BoardStatusTransition;
import com.aip.platform.pm.util.IssueHierarchyValidator;
import com.aip.platform.pm.util.IssueKeyGenerator;
import com.aip.platform.pm.util.IssueQueryFilter;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/**
 * 议题服务实现
 *
 * <p>创建议题时先原子递增项目计数器，再在同一事务内使用最新序号生成项目内唯一编号。</p>
 */
@Service
@RequiredArgsConstructor
public class IssueServiceImpl extends ServiceImpl<PmIssueMapper, PmIssue> implements IIssueService {

    private static final Set<String> MEMBER_ROLES = Set.of("OWNER", "ADMIN", "MEMBER");

    private final PmProjectMapper projectMapper;

    private final PmProjectMemberMapper memberMapper;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long createIssue(IssueCreateDTO dto) {
        if (dto == null || dto.getProjectId() == null || dto.getSummary() == null
                || dto.getSummary().trim().isEmpty()) {
            throw new BusinessException("项目ID和议题标题不能为空");
        }

        Long projectId = dto.getProjectId();
        requireProject(projectId);
        requireMember(projectId);

        String issueType = normalize(dto.getIssueType());
        String severity = normalize(dto.getSeverity());
        String parentType = resolveParentType(dto.getParentIssueId(), projectId);
        IssueHierarchyValidator.validate(issueType, parentType, severity);

        if (projectMapper.incrementIssueSeq(projectId) != 1) {
            throw new BusinessException("议题编号生成失败，请重试");
        }

        PmProject updatedProject = requireProject(projectId);
        Long issueNo = updatedProject.getIssueSeq();
        if (issueNo == null) {
            throw new BusinessException("项目议题序号异常");
        }
        String issueKey = IssueKeyGenerator.generate(updatedProject.getProjectKey(), issueNo);

        PmIssue issue = new PmIssue();
        issue.setProjectId(projectId);
        issue.setIssueNo(issueNo);
        issue.setIssueKey(issueKey);
        issue.setIssueType(issueType);
        issue.setSummary(dto.getSummary().trim());
        issue.setDescription(dto.getDescription());
        issue.setParentIssueId(dto.getParentIssueId());
        issue.setSprintId(dto.getSprintId());
        issue.setStatus(normalizeOrDefault(dto.getStatus(), "TODO"));
        issue.setPriority(normalizeOrDefault(dto.getPriority(), "NORMAL"));
        issue.setSeverity(severity);
        issue.setAssigneeId(dto.getAssigneeId());
        issue.setReporterId(SecurityUtils.getUserId());
        issue.setBacklogOrder(dto.getBacklogOrder() == null ? 0 : dto.getBacklogOrder());
        issue.setDelFlag(0);
        issue.setCreateBy(SecurityUtils.getUsername());

        if (baseMapper.insert(issue) != 1) {
            throw new BusinessException("议题保存失败");
        }
        return issue.getIssueId();
    }

    @Override
    public List<PmIssue> listIssues(IssueQueryDTO query) {
        IssueQueryDTO effective = query == null ? new IssueQueryDTO() : query;
        LambdaQueryWrapper<PmIssue> wrapper = new LambdaQueryWrapper<PmIssue>()
                .eq(PmIssue::getDelFlag, 0)
                .orderByAsc(PmIssue::getBacklogOrder)
                .orderByAsc(PmIssue::getIssueId);

        if (effective.getProjectId() != null) {
            requireProject(effective.getProjectId());
            requireMember(effective.getProjectId());
            wrapper.eq(PmIssue::getProjectId, effective.getProjectId());
        } else if (!SecurityUtils.isSuperAdmin()) {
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
            List<Long> projectIds = memberships.stream()
                    .map(PmProjectMember::getProjectId)
                    .filter(Objects::nonNull)
                    .distinct()
                    .toList();
            if (projectIds.isEmpty()) {
                return Collections.emptyList();
            }
            wrapper.in(PmIssue::getProjectId, projectIds);
        }

        return IssueQueryFilter.apply(baseMapper.selectList(wrapper), effective);
    }

    @Override
    public PmIssue getIssue(Long issueId) {
        if (issueId == null) {
            throw new BusinessException("议题ID不能为空");
        }
        PmIssue issue = baseMapper.selectById(issueId);
        if (issue == null || (issue.getDelFlag() != null && issue.getDelFlag() == 2)) {
            throw new BusinessException("议题不存在或已被删除");
        }
        requireMember(issue.getProjectId());
        return issue;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void updateIssue(IssueUpdateDTO dto) {
        if (dto == null || dto.getIssueId() == null) {
            throw new BusinessException("议题ID不能为空");
        }
        PmIssue existing = baseMapper.selectById(dto.getIssueId());
        if (existing == null || (existing.getDelFlag() != null && existing.getDelFlag() == 2)) {
            throw new BusinessException("议题不存在或已被删除");
        }
        requireMember(existing.getProjectId());

        PmIssue issue = new PmIssue();
        issue.setIssueId(dto.getIssueId());
        issue.setSummary(dto.getSummary() == null ? null : dto.getSummary().trim());
        issue.setDescription(dto.getDescription());
        issue.setStatus(normalize(dto.getStatus()));
        issue.setPriority(normalize(dto.getPriority()));
        issue.setSeverity(normalize(dto.getSeverity()));
        issue.setAssigneeId(dto.getAssigneeId());
        issue.setSprintId(dto.getSprintId());
        issue.setBacklogOrder(dto.getBacklogOrder());
        issue.setUpdateBy(SecurityUtils.getUsername());
        baseMapper.updateById(issue);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void reorderBacklog(BacklogReorderDTO dto) {
        if (dto == null || dto.getProjectId() == null || dto.getIssueIds() == null || dto.getIssueIds().isEmpty()) {
            throw new BusinessException("项目ID和有序议题列表不能为空");
        }
        requireProject(dto.getProjectId());
        requireMember(dto.getProjectId());

        List<PmIssue> issues = baseMapper.selectBatchIds(dto.getIssueIds());
        List<PmIssue> ordered = BacklogOrderApplier.apply(issues, dto.getProjectId(), dto.getIssueIds());
        for (int i = 0; i < ordered.size(); i++) {
            PmIssue update = new PmIssue();
            update.setIssueId(ordered.get(i).getIssueId());
            update.setBacklogOrder(ordered.get(i).getBacklogOrder());
            update.setUpdateBy(SecurityUtils.getUsername());
            baseMapper.updateById(update);
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void moveStatus(Long issueId, String status) {
        if (issueId == null) {
            throw new BusinessException("议题ID不能为空");
        }
        PmIssue issue = baseMapper.selectById(issueId);
        if (issue == null || (issue.getDelFlag() != null && issue.getDelFlag() == 2)) {
            throw new BusinessException("议题不存在或已被删除");
        }
        requireMember(issue.getProjectId());

        String target = BoardStatusTransition.apply(issue.getStatus(), status);
        PmIssue update = new PmIssue();
        update.setIssueId(issueId);
        update.setStatus(target);
        update.setUpdateBy(SecurityUtils.getUsername());
        baseMapper.updateById(update);
    }

    private PmProject requireProject(Long projectId) {
        PmProject project = projectMapper.selectById(projectId);
        if (project == null || (project.getDelFlag() != null && project.getDelFlag() == 2)) {
            throw new BusinessException("项目不存在或已被删除");
        }
        return project;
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

    private String resolveParentType(Long parentIssueId, Long projectId) {
        if (parentIssueId == null) {
            return null;
        }
        PmIssue parent = baseMapper.selectOne(new LambdaQueryWrapper<PmIssue>()
                .eq(PmIssue::getIssueId, parentIssueId)
                .eq(PmIssue::getProjectId, projectId)
                .eq(PmIssue::getDelFlag, 0));
        if (parent == null) {
            throw new BusinessException("父议题不存在或不属于该项目");
        }
        return parent.getIssueType();
    }

    private String normalize(String value) {
        return value == null || value.trim().isEmpty() ? null : value.trim().toUpperCase(Locale.ROOT);
    }

    private String normalizeOrDefault(String value, String defaultValue) {
        String normalized = normalize(value);
        return normalized == null ? defaultValue : normalized;
    }
}
