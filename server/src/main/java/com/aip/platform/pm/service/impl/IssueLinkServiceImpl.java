package com.aip.platform.pm.service.impl;

import com.aip.platform.common.BusinessException;
import com.aip.platform.common.SecurityUtils;
import com.aip.platform.pm.dto.IssueLinkCreateDTO;
import com.aip.platform.pm.entity.PmIssue;
import com.aip.platform.pm.entity.PmIssueLink;
import com.aip.platform.pm.entity.PmProject;
import com.aip.platform.pm.entity.PmProjectMember;
import com.aip.platform.pm.mapper.PmIssueLinkMapper;
import com.aip.platform.pm.mapper.PmIssueMapper;
import com.aip.platform.pm.mapper.PmProjectMapper;
import com.aip.platform.pm.mapper.PmProjectMemberMapper;
import com.aip.platform.pm.service.IIssueLinkService;
import com.aip.platform.pm.util.IssueLinkCycleDetector;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * 议题关联服务实现
 */
@Service
@RequiredArgsConstructor
public class IssueLinkServiceImpl extends ServiceImpl<PmIssueLinkMapper, PmIssueLink> implements IIssueLinkService {

    private static final Set<String> MEMBER_ROLES = Set.of("OWNER", "ADMIN", "MEMBER");

    private final PmIssueMapper issueMapper;

    private final PmProjectMapper projectMapper;

    private final PmProjectMemberMapper memberMapper;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long createLink(IssueLinkCreateDTO dto) {
        if (dto == null || dto.getFromIssueId() == null || dto.getToIssueId() == null) {
            throw new BusinessException("来源议题ID和目标议题ID不能为空");
        }
        PmIssue from = requireIssue(dto.getFromIssueId());
        PmIssue to = requireIssue(dto.getToIssueId());
        if (!Objects.equals(from.getProjectId(), to.getProjectId())) {
            throw new BusinessException("只能在项目内创建议题关联");
        }
        requireProject(from.getProjectId());
        requireMember(from.getProjectId());

        List<PmIssueLink> existing = baseMapper.selectList(new LambdaQueryWrapper<PmIssueLink>()
                .eq(PmIssueLink::getProjectId, from.getProjectId())
                .eq(PmIssueLink::getDelFlag, 0));
        IssueLinkCycleDetector.validate(dto.getFromIssueId(), dto.getToIssueId(), dto.getLinkType(), existing);

        PmIssueLink link = new PmIssueLink();
        link.setProjectId(from.getProjectId());
        link.setFromIssueId(dto.getFromIssueId());
        link.setToIssueId(dto.getToIssueId());
        link.setLinkType(dto.getLinkType().trim().toLowerCase());
        link.setDelFlag(0);
        link.setCreateBy(SecurityUtils.getUsername());
        baseMapper.insert(link);
        return link.getLinkId();
    }

    @Override
    public List<PmIssueLink> listLinks(Long issueId) {
        if (issueId == null) {
            throw new BusinessException("议题ID不能为空");
        }
        PmIssue issue = requireIssue(issueId);
        requireMember(issue.getProjectId());
        return baseMapper.selectList(new LambdaQueryWrapper<PmIssueLink>()
                .eq(PmIssueLink::getProjectId, issue.getProjectId())
                .eq(PmIssueLink::getDelFlag, 0)
                .and(wrapper -> wrapper.eq(PmIssueLink::getFromIssueId, issueId)
                        .or().eq(PmIssueLink::getToIssueId, issueId)));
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
