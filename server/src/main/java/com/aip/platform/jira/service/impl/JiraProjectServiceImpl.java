package com.aip.platform.jira.service.impl;

import cn.hutool.core.util.StrUtil;
import com.aip.platform.common.BusinessException;
import com.aip.platform.common.PageQuery;
import com.aip.platform.common.PageResult;
import com.aip.platform.common.SecurityUtils;
import com.aip.platform.jira.JiraConstants;
import com.aip.platform.jira.entity.JiraProject;
import com.aip.platform.jira.entity.JiraProjectMember;
import com.aip.platform.jira.entity.JiraIssueType;
import com.aip.platform.jira.entity.JiraStatus;
import com.aip.platform.jira.mapper.JiraIssueTypeMapper;
import com.aip.platform.jira.mapper.JiraProjectMapper;
import com.aip.platform.jira.mapper.JiraProjectMemberMapper;
import com.aip.platform.jira.mapper.JiraStatusMapper;
import com.aip.platform.jira.service.IJiraProjectService;
import com.aip.platform.jira.util.JiraValidators;
import com.aip.platform.system.entity.User;
import com.aip.platform.system.service.ISysUserService;
import com.aip.platform.system.vo.PageParam;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * JIRA 项目业务实现
 *
 * <p>数据权限：超管可见全部项目；其他用户可见「负责人是自己」或「自己是成员」的项目。
 * 该过滤在 {@link JiraProjectMapper#PROJECT_CONDITIONS} 的 {@code <if test="!isAdmin">} 分支完成。</p>
 */
@Service
@RequiredArgsConstructor
public class JiraProjectServiceImpl extends ServiceImpl<JiraProjectMapper, JiraProject>
        implements IJiraProjectService {

    private final JiraProjectMemberMapper memberMapper;
    private final JiraIssueTypeMapper typeMapper;
    private final JiraStatusMapper statusMapper;
    private final ISysUserService userService;

    @Override
    public PageResult<JiraProject> selectPage(PageQuery query, JiraProject q) {
        JiraProject condition = q == null ? new JiraProject() : q;
        boolean admin = SecurityUtils.isSuperAdmin();
        Long userId = SecurityUtils.getUserId();

        if (PageParam.isNoPaging(query)) {
            List<JiraProject> all = baseMapper.selectProjectList(condition, admin, userId);
            return PageResult.page(all, 1, Math.max(all.size(), 1));
        }
        IPage<JiraProject> page = new Page<>(query.getPageNum(), query.getPageSize());
        IPage<JiraProject> result = baseMapper.selectProjectPage(page, condition, admin, userId);
        return PageResult.of(result.getRecords(), result.getTotal(), result.getCurrent(), result.getSize());
    }

    @Override
    public List<JiraProject> selectList(JiraProject q) {
        JiraProject condition = q == null ? new JiraProject() : q;
        return baseMapper.selectProjectList(condition, SecurityUtils.isSuperAdmin(), SecurityUtils.getUserId());
    }

    @Override
    public JiraProject selectById(Long projectId) {
        JiraProject project = requireProject(projectId);
        assertProjectVisible(projectId);
        // 成员数由 Mapper 子查询回填（可见性已校验，此处直接取）
        JiraProject q = new JiraProject();
        q.setProjectId(projectId);
        List<JiraProject> rows = baseMapper.selectProjectList(q, true, SecurityUtils.getUserId());
        if (!rows.isEmpty()) {
            project.setMemberCount(rows.get(0).getMemberCount());
        }
        return project;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public JiraProject insertProject(JiraProject project) {
        if (project == null) {
            throw new BusinessException("项目参数不能为空");
        }
        if (StrUtil.isBlank(project.getName())) {
            throw new BusinessException("项目名称不能为空");
        }
        String key = JiraValidators.normalizeKey(project.getProjectKey());
        project.setProjectKey(key);

        Long exist = baseMapper.selectCount(
                new LambdaQueryWrapper<JiraProject>().eq(JiraProject::getProjectKey, key));
        if (exist != null && exist > 0) {
            throw new BusinessException("项目键已存在");
        }

        if (project.getOwnerId() == null) {
            project.setOwnerId(SecurityUtils.getUserId());
        }
        User owner = userService.selectUserById(project.getOwnerId());
        if (owner == null) {
            throw new BusinessException("项目负责人不存在");
        }
        project.setOwnerName(displayName(owner));
        if (StrUtil.isBlank(project.getType())) {
            project.setType("SOFTWARE");
        }
        project.setStatus(JiraConstants.PROJECT_ENABLED);
        project.setIssueSeq(0L);
        baseMapper.insert(project);

        initProjectDefaults(project.getProjectId());
        return project;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int updateProject(JiraProject project) {
        if (project == null || project.getProjectId() == null) {
            throw new BusinessException("项目ID不能为空");
        }
        JiraProject db = requireProject(project.getProjectId());
        if (StrUtil.isNotBlank(project.getProjectKey())
                && !db.getProjectKey().equals(project.getProjectKey().trim().toUpperCase(java.util.Locale.ROOT))) {
            throw new BusinessException("项目键创建后不可修改");
        }
        if (StrUtil.isNotBlank(project.getName()) && project.getName().trim().isEmpty()) {
            throw new BusinessException("项目名称不能为空");
        }
        if (project.getOwnerId() != null) {
            User owner = userService.selectUserById(project.getOwnerId());
            if (owner == null) {
                throw new BusinessException("项目负责人不存在");
            }
            project.setOwnerName(displayName(owner));
        }
        // 键与序号不参与更新
        project.setProjectKey(null);
        project.setIssueSeq(null);
        return baseMapper.updateById(project);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int deleteProjects(List<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            throw new BusinessException("请选择要删除的项目");
        }
        int n = 0;
        for (Long id : ids) {
            requireProject(id);
            n += baseMapper.deleteById(id);
        }
        return n;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int archive(Long projectId, boolean archive) {
        requireProject(projectId);
        JiraProject update = new JiraProject();
        update.setProjectId(projectId);
        update.setStatus(archive ? JiraConstants.PROJECT_ARCHIVED : JiraConstants.PROJECT_ENABLED);
        return baseMapper.updateById(update);
    }

    @Override
    public List<JiraProjectMember> selectMembers(Long projectId) {
        requireProject(projectId);
        assertProjectVisible(projectId);
        return memberMapper.selectMembersByProject(projectId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int insertMember(JiraProjectMember member) {
        if (member == null || member.getProjectId() == null || member.getUserId() == null) {
            throw new BusinessException("项目与成员均不能为空");
        }
        requireProject(member.getProjectId());
        assertProjectAdmin(member.getProjectId());
        User user = userService.selectUserById(member.getUserId());
        if (user == null) {
            throw new BusinessException("用户不存在");
        }
        Long exist = memberMapper.selectCount(new LambdaQueryWrapper<JiraProjectMember>()
                .eq(JiraProjectMember::getProjectId, member.getProjectId())
                .eq(JiraProjectMember::getUserId, member.getUserId()));
        if (exist != null && exist > 0) {
            throw new BusinessException("该用户已是项目成员");
        }
        if (StrUtil.isBlank(member.getRole())) {
            member.setRole(JiraConstants.ROLE_MEMBER);
        }
        return memberMapper.insert(member);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int updateMember(JiraProjectMember member) {
        if (member == null || member.getMemberId() == null) {
            throw new BusinessException("成员ID不能为空");
        }
        JiraProjectMember db = memberMapper.selectById(member.getMemberId());
        if (db == null) {
            throw new BusinessException("成员记录不存在");
        }
        assertProjectAdmin(db.getProjectId());
        member.setProjectId(null);
        member.setUserId(null);
        return memberMapper.updateById(member);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int deleteMember(Long memberId) {
        if (memberId == null) {
            throw new BusinessException("成员ID不能为空");
        }
        JiraProjectMember db = memberMapper.selectById(memberId);
        if (db == null) {
            throw new BusinessException("成员记录不存在");
        }
        assertProjectAdmin(db.getProjectId());
        return memberMapper.deleteById(memberId);
    }

    // ==================== 校验辅助 ====================

    @Override
    public JiraProject requireProject(Long projectId) {
        if (projectId == null) {
            throw new BusinessException("项目ID不能为空");
        }
        JiraProject project = baseMapper.selectById(projectId);
        if (project == null) {
            throw new BusinessException("项目不存在或已被删除");
        }
        return project;
    }

    @Override
    public void assertProjectVisible(Long projectId) {
        if (SecurityUtils.isSuperAdmin()) {
            return;
        }
        JiraProject project = requireProject(projectId);
        Long userId = SecurityUtils.getUserId();
        if (userId != null && userId.equals(project.getOwnerId())) {
            return;
        }
        Long cnt = memberMapper.selectCount(new LambdaQueryWrapper<JiraProjectMember>()
                .eq(JiraProjectMember::getProjectId, projectId)
                .eq(JiraProjectMember::getUserId, userId));
        if (cnt == null || cnt == 0) {
            throw new BusinessException("无权访问该项目");
        }
    }

    @Override
    public void assertIssueWritable(Long projectId) {
        if (SecurityUtils.isSuperAdmin()) {
            return;
        }
        Long userId = SecurityUtils.getUserId();
        JiraProjectMember member = memberMapper.selectOne(new LambdaQueryWrapper<JiraProjectMember>()
                .eq(JiraProjectMember::getProjectId, projectId)
                .eq(JiraProjectMember::getUserId, userId)
                .last("LIMIT 1"));
        if (member == null) {
            throw new BusinessException("仅项目成员可操作该项目 Issue");
        }
        if (JiraConstants.ROLE_GUEST.equals(member.getRole())) {
            throw new BusinessException("访客为只读角色，无法编辑 Issue");
        }
    }

    @Override
    public void assertProjectAdmin(Long projectId) {
        if (SecurityUtils.isSuperAdmin()) {
            return;
        }
        Long userId = SecurityUtils.getUserId();
        JiraProjectMember member = memberMapper.selectOne(new LambdaQueryWrapper<JiraProjectMember>()
                .eq(JiraProjectMember::getProjectId, projectId)
                .eq(JiraProjectMember::getUserId, userId)
                .last("LIMIT 1"));
        if (member == null || !JiraConstants.ROLE_ADMIN.equals(member.getRole())) {
            throw new BusinessException("仅项目管理员可执行该操作");
        }
    }

    // ==================== 私有辅助 ====================

    /**
     * 新建项目时预置默认 Issue 类型、状态，并把创建者加入为项目管理员
     */
    private void initProjectDefaults(Long projectId) {
        String[][] types = {
                {"史诗", "EPIC", "warning", "0"},
                {"故事", "STORY", "primary", "1"},
                {"任务", "TASK", "info", "1"},
                {"缺陷", "BUG", "danger", "1"}
        };
        for (int i = 0; i < types.length; i++) {
            JiraIssueType type = new JiraIssueType();
            type.setProjectId(projectId);
            type.setName(types[i][0]);
            type.setIcon(types[i][1]);
            type.setColor(types[i][2]);
            type.setEnableSubtask(Integer.valueOf(types[i][3]));
            type.setEnabled(1);
            type.setSort(i + 1);
            typeMapper.insert(type);
        }

        String[][] statuses = {
                {"待办", "TODO"},
                {"进行中", "DOING"},
                {"待验收", "DOING"},
                {"完成", "DONE"}
        };
        for (int i = 0; i < statuses.length; i++) {
            JiraStatus status = new JiraStatus();
            status.setProjectId(projectId);
            status.setName(statuses[i][0]);
            status.setCategory(statuses[i][1]);
            status.setSort(i + 1);
            statusMapper.insert(status);
        }

        Long creator = SecurityUtils.getUserId();
        if (creator != null) {
            JiraProjectMember member = new JiraProjectMember();
            member.setProjectId(projectId);
            member.setUserId(creator);
            member.setRole(JiraConstants.ROLE_ADMIN);
            memberMapper.insert(member);
        }
    }

    private String displayName(User user) {
        if (user == null) {
            return null;
        }
        return StrUtil.isBlank(user.getNickname()) ? user.getUsername() : user.getNickname();
    }
}
