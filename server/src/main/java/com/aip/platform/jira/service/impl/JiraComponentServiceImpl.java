package com.aip.platform.jira.service.impl;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import com.aip.platform.common.BusinessException;
import com.aip.platform.jira.JiraConstants;
import com.aip.platform.jira.entity.JiraComponent;
import com.aip.platform.jira.entity.JiraIssue;
import com.aip.platform.jira.entity.JiraProject;
import com.aip.platform.jira.mapper.JiraComponentMapper;
import com.aip.platform.jira.mapper.JiraIssueMapper;
import com.aip.platform.jira.service.IJiraComponentService;
import com.aip.platform.jira.service.IJiraProjectService;
import com.aip.platform.system.entity.User;
import com.aip.platform.system.service.ISysUserService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * JIRA 组件维护入口实现（验收缺口 G3）
 *
 * <p>spec 组件管理：项目内维护，含名称、描述、默认经办人（可空，存在性校验）；
 * 默认经办人兜底指派逻辑在 JiraIssueServiceImpl（已验收通过）。</p>
 */
@Service
@RequiredArgsConstructor
public class JiraComponentServiceImpl extends ServiceImpl<JiraComponentMapper, JiraComponent>
        implements IJiraComponentService {

    private final JiraIssueMapper issueMapper;
    private final IJiraProjectService projectService;
    private final ISysUserService userService;

    @Override
    public List<JiraComponent> selectComponents(Long projectId) {
        if (projectId == null) {
            throw new BusinessException("项目ID不能为空");
        }
        projectService.assertProjectVisible(projectId);
        List<JiraComponent> rows = list(new LambdaQueryWrapper<JiraComponent>()
                .eq(JiraComponent::getProjectId, projectId)
                .orderByAsc(JiraComponent::getComponentId));
        fillAssigneeNames(rows);
        return rows;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public JiraComponent insertComponent(JiraComponent component) {
        if (component == null || component.getProjectId() == null) {
            throw new BusinessException("所属项目不能为空");
        }
        JiraProject project = assertWritableProject(component.getProjectId());
        String name = StrUtil.trimToEmpty(component.getName());
        if (name.isEmpty()) {
            throw new BusinessException("组件名称不能为空");
        }
        assertNameUnique(project.getProjectId(), name, null);
        component.setName(name);
        resolveAssignee(component.getDefaultAssigneeId());
        save(component);
        return component;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int updateComponent(JiraComponent component) {
        if (component == null || component.getComponentId() == null) {
            throw new BusinessException("组件 ID 不能为空");
        }
        JiraComponent db = requireComponent(component.getComponentId());
        assertWritableProject(db.getProjectId());
        JiraComponent patch = new JiraComponent();
        patch.setComponentId(component.getComponentId());
        if (component.getName() != null) {
            String name = component.getName().trim();
            if (name.isEmpty()) {
                throw new BusinessException("组件名称不能为空");
            }
            if (!name.equals(db.getName())) {
                assertNameUnique(db.getProjectId(), name, component.getComponentId());
            }
            patch.setName(name);
        }
        patch.setDescription(component.getDescription());
        if (component.getDefaultAssigneeId() != null) {
            resolveAssignee(component.getDefaultAssigneeId());
        }
        patch.setDefaultAssigneeId(component.getDefaultAssigneeId());
        return baseMapper.updateById(patch);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int deleteComponents(List<Long> ids) {
        if (CollUtil.isEmpty(ids)) {
            throw new BusinessException("请选择要删除的组件");
        }
        int n = 0;
        for (Long id : ids) {
            JiraComponent db = requireComponent(id);
            assertWritableProject(db.getProjectId());
            // 引用其的 Issue 置空 component_id（归属消失，Issue 不受影响）
            issueMapper.update(null, new LambdaUpdateWrapper<JiraIssue>()
                    .set(JiraIssue::getComponentId, null)
                    .eq(JiraIssue::getComponentId, id));
            n += baseMapper.deleteById(id);
        }
        return n;
    }

    // ==================== 私有辅助 ====================

    /** 默认经办人姓名冗余（展示用） */
    private void fillAssigneeNames(List<JiraComponent> rows) {
        List<Long> userIds = rows.stream()
                .map(JiraComponent::getDefaultAssigneeId)
                .filter(java.util.Objects::nonNull)
                .distinct()
                .collect(Collectors.toList());
        if (userIds.isEmpty()) {
            return;
        }
        Map<Long, String> nameMap = new java.util.HashMap<>();
        for (Long uid : userIds) {
            User user = userService.selectUserById(uid);
            nameMap.put(uid, user == null ? String.valueOf(uid)
                    : StrUtil.blankToDefault(user.getNickname(), user.getUsername()));
        }
        for (JiraComponent row : rows) {
            if (row.getDefaultAssigneeId() != null) {
                row.setDefaultAssigneeName(nameMap.get(row.getDefaultAssigneeId()));
            }
        }
    }

    /** 默认经办人存在性校验（非空时） */
    private void resolveAssignee(Long defaultAssigneeId) {
        if (defaultAssigneeId == null) {
            return;
        }
        User user = userService.selectUserById(defaultAssigneeId);
        if (user == null) {
            throw new BusinessException("默认经办人不存在");
        }
    }

    private JiraProject assertWritableProject(Long projectId) {
        JiraProject project = projectService.requireProject(projectId);
        if (JiraConstants.PROJECT_ARCHIVED.equals(project.getStatus())) {
            throw new BusinessException("项目已归档，无法维护组件");
        }
        projectService.assertIssueWritable(projectId);
        return project;
    }

    private JiraComponent requireComponent(Long componentId) {
        JiraComponent component = baseMapper.selectById(componentId);
        if (component == null) {
            throw new BusinessException("组件不存在或已被删除");
        }
        return component;
    }

    private void assertNameUnique(Long projectId, String name, Long excludeComponentId) {
        Long cnt = baseMapper.selectCount(new LambdaQueryWrapper<JiraComponent>()
                .eq(JiraComponent::getProjectId, projectId)
                .eq(JiraComponent::getName, name)
                .ne(excludeComponentId != null, JiraComponent::getComponentId, excludeComponentId));
        if (cnt != null && cnt > 0) {
            throw new BusinessException("组件名称已存在：" + name);
        }
    }
}
