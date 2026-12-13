package com.aip.platform.pm.service.impl;

import com.aip.platform.common.BusinessException;
import com.aip.platform.common.SecurityUtils;
import com.aip.platform.pm.dto.ProjectCreateDTO;
import com.aip.platform.pm.dto.ProjectMemberDTO;
import com.aip.platform.pm.dto.ProjectQueryDTO;
import com.aip.platform.pm.dto.ProjectUpdateDTO;
import com.aip.platform.pm.entity.PmProject;
import com.aip.platform.pm.entity.PmProjectMember;
import com.aip.platform.pm.mapper.PmProjectMapper;
import com.aip.platform.pm.mapper.PmProjectMemberMapper;
import com.aip.platform.pm.service.IProjectService;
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
 * 项目服务实现
 *
 * <p>查询按项目成员过滤，写操作再校验 OWNER / ADMIN 角色；超管通过 SecurityUtils 放行。</p>
 */
@Service
@RequiredArgsConstructor
public class ProjectServiceImpl extends ServiceImpl<PmProjectMapper, PmProject> implements IProjectService {

    private static final Set<String> MEMBER_ROLES = Set.of("OWNER", "ADMIN", "MEMBER");

    private final PmProjectMemberMapper memberMapper;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long createProject(ProjectCreateDTO dto) {
        if (dto == null || dto.getProjectKey() == null || dto.getProjectName() == null) {
            throw new BusinessException("项目标识和名称不能为空");
        }
        String key = dto.getProjectKey().trim().toUpperCase(Locale.ROOT);
        if (!key.matches("[A-Z0-9_]{2,32}")) {
            throw new BusinessException("项目标识仅允许 2-32 位大写字母、数字或下划线");
        }
        PmProject exists = baseMapper.selectOne(new LambdaQueryWrapper<PmProject>()
                .eq(PmProject::getProjectKey, key)
                .eq(PmProject::getDelFlag, 0));
        if (exists != null) {
            throw new BusinessException("项目标识已存在");
        }

        PmProject project = new PmProject();
        project.setProjectKey(key);
        project.setProjectName(dto.getProjectName().trim());
        project.setDescription(dto.getDescription());
        project.setLeadUserId(dto.getLeadUserId() == null ? SecurityUtils.getUserId() : dto.getLeadUserId());
        project.setIssueSeq(0L);
        project.setStatus("ACTIVE");
        project.setDelFlag(0);
        baseMapper.insert(project);

        PmProjectMember owner = new PmProjectMember();
        owner.setProjectId(project.getProjectId());
        owner.setUserId(SecurityUtils.getUserId());
        owner.setRole("OWNER");
        owner.setDelFlag(0);
        memberMapper.insert(owner);
        return project.getProjectId();
    }

    @Override
    public List<PmProject> listMyProjects(ProjectQueryDTO query) {
        if (SecurityUtils.isSuperAdmin()) {
            return filter(baseMapper.selectList(new LambdaQueryWrapper<PmProject>()
                    .eq(PmProject::getDelFlag, 0)), query);
        }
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
        return filter(baseMapper.selectBatchIds(projectIds), query);
    }

    @Override
    public PmProject getProject(Long projectId) {
        if (projectId == null) {
            throw new BusinessException("项目ID不能为空");
        }
        if (!SecurityUtils.isSuperAdmin()) {
            requireMember(projectId, false);
        }
        PmProject project = baseMapper.selectById(projectId);
        if (project == null || (project.getDelFlag() != null && project.getDelFlag() == 2)) {
            throw new BusinessException("项目不存在或已被删除");
        }
        return project;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void updateProject(ProjectUpdateDTO dto) {
        if (dto == null || dto.getProjectId() == null) {
            throw new BusinessException("项目ID不能为空");
        }
        if (!SecurityUtils.isSuperAdmin()) {
            requireMember(dto.getProjectId(), true);
        }
        PmProject project = new PmProject();
        project.setProjectId(dto.getProjectId());
        project.setProjectName(dto.getProjectName());
        project.setDescription(dto.getDescription());
        project.setLeadUserId(dto.getLeadUserId());
        project.setStatus(dto.getStatus());
        baseMapper.updateById(project);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteProject(Long projectId) {
        if (projectId == null) {
            throw new BusinessException("项目ID不能为空");
        }
        if (!SecurityUtils.isSuperAdmin()) {
            requireMember(projectId, true);
        }
        baseMapper.deleteById(projectId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void addMember(ProjectMemberDTO dto) {
        if (dto == null || dto.getProjectId() == null || dto.getUserId() == null) {
            throw new BusinessException("项目ID和用户ID不能为空");
        }
        if (!MEMBER_ROLES.contains(dto.getRole())) {
            throw new BusinessException("项目角色不合法");
        }
        if (!SecurityUtils.isSuperAdmin()) {
            requireMember(dto.getProjectId(), true);
        }
        PmProjectMember member = new PmProjectMember();
        member.setProjectId(dto.getProjectId());
        member.setUserId(dto.getUserId());
        member.setRole(dto.getRole());
        member.setDelFlag(0);
        memberMapper.insert(member);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void removeMember(Long projectId, Long userId) {
        if (projectId == null || userId == null) {
            throw new BusinessException("项目ID和用户ID不能为空");
        }
        if (!SecurityUtils.isSuperAdmin()) {
            requireMember(projectId, true);
        }
        memberMapper.delete(new LambdaQueryWrapper<PmProjectMember>()
                .eq(PmProjectMember::getProjectId, projectId)
                .eq(PmProjectMember::getUserId, userId));
    }

    private void requireMember(Long projectId, boolean requireManager) {
        PmProjectMember member = memberMapper.selectOne(new LambdaQueryWrapper<PmProjectMember>()
                .eq(PmProjectMember::getProjectId, projectId)
                .eq(PmProjectMember::getUserId, SecurityUtils.getUserId())
                .eq(PmProjectMember::getDelFlag, 0));
        if (member == null) {
            throw new BusinessException("项目不存在或无权访问");
        }
        if (requireManager && !("OWNER".equals(member.getRole()) || "ADMIN".equals(member.getRole()))) {
            throw new BusinessException("权限不足，仅项目负责人或管理员可执行该操作");
        }
    }

    private List<PmProject> filter(List<PmProject> projects, ProjectQueryDTO query) {
        if (projects == null || projects.isEmpty()) {
            return Collections.emptyList();
        }
        if (query == null) {
            return projects;
        }
        return projects.stream()
                .filter(p -> query.getProjectName() == null || query.getProjectName().trim().isEmpty()
                        || (p.getProjectName() != null && p.getProjectName().contains(query.getProjectName().trim())))
                .filter(p -> query.getStatus() == null || query.getStatus().trim().isEmpty()
                        || query.getStatus().trim().equals(p.getStatus()))
                .toList();
    }
}
