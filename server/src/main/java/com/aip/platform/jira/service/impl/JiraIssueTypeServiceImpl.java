package com.aip.platform.jira.service.impl;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import com.aip.platform.common.BusinessException;
import com.aip.platform.jira.JiraConstants;
import com.aip.platform.jira.entity.JiraIssue;
import com.aip.platform.jira.entity.JiraIssueType;
import com.aip.platform.jira.entity.JiraProject;
import com.aip.platform.jira.mapper.JiraFieldBindingMapper;
import com.aip.platform.jira.mapper.JiraIssueMapper;
import com.aip.platform.jira.mapper.JiraIssueTypeMapper;
import com.aip.platform.jira.service.IJiraIssueTypeService;
import com.aip.platform.jira.service.IJiraProjectService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * JIRA Issue 类型维护入口实现（验收缺口 G5）
 *
 * <p>spec：类型可在项目内新增与停用；停用类型不影响既有 Issue
 * （新建下拉过滤 enabled=1 的读取侧逻辑已验收）。删除走被引用保护：
 * 被 Issue 或字段绑定引用时拒绝并提示数量。</p>
 */
@Service
@RequiredArgsConstructor
public class JiraIssueTypeServiceImpl extends ServiceImpl<JiraIssueTypeMapper, JiraIssueType>
        implements IJiraIssueTypeService {

    private final JiraIssueMapper issueMapper;
    private final JiraFieldBindingMapper bindingMapper;
    private final IJiraProjectService projectService;

    @Override
    public List<JiraIssueType> selectTypes(Long projectId) {
        if (projectId == null) {
            throw new BusinessException("项目ID不能为空");
        }
        projectService.assertProjectVisible(projectId);
        return list(new LambdaQueryWrapper<JiraIssueType>()
                .eq(JiraIssueType::getProjectId, projectId)
                .orderByAsc(JiraIssueType::getSort)
                .orderByAsc(JiraIssueType::getTypeId));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public JiraIssueType insertType(JiraIssueType type) {
        if (type == null || type.getProjectId() == null) {
            throw new BusinessException("所属项目不能为空");
        }
        JiraProject project = assertWritableProject(type.getProjectId());
        String name = StrUtil.trimToEmpty(type.getName());
        if (name.isEmpty()) {
            throw new BusinessException("类型名称不能为空");
        }
        assertNameUnique(project.getProjectId(), name, null);
        type.setName(name);
        if (type.getEnableSubtask() == null) {
            type.setEnableSubtask(1);
        }
        assertFlag(type.getEnableSubtask(), "是否允许子任务");
        if (type.getEnabled() == null) {
            type.setEnabled(1);
        }
        assertFlag(type.getEnabled(), "是否启用");
        if (type.getSort() == null) {
            Integer maxSort = list(new LambdaQueryWrapper<JiraIssueType>()
                            .eq(JiraIssueType::getProjectId, project.getProjectId())
                            .orderByDesc(JiraIssueType::getSort).last("LIMIT 1"))
                    .stream().findFirst().map(JiraIssueType::getSort).orElse(null);
            type.setSort(maxSort == null ? 1 : maxSort + 1);
        }
        save(type);
        return type;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int updateType(JiraIssueType type) {
        if (type == null || type.getTypeId() == null) {
            throw new BusinessException("类型 ID 不能为空");
        }
        JiraIssueType db = requireType(type.getTypeId());
        assertWritableProject(db.getProjectId());
        JiraIssueType patch = new JiraIssueType();
        patch.setTypeId(type.getTypeId());
        if (type.getName() != null) {
            String name = type.getName().trim();
            if (name.isEmpty()) {
                throw new BusinessException("类型名称不能为空");
            }
            if (!name.equals(db.getName())) {
                assertNameUnique(db.getProjectId(), name, type.getTypeId());
            }
            patch.setName(name);
        }
        patch.setIcon(type.getIcon());
        patch.setColor(type.getColor());
        if (type.getEnableSubtask() != null) {
            assertFlag(type.getEnableSubtask(), "是否允许子任务");
            patch.setEnableSubtask(type.getEnableSubtask());
        }
        if (type.getEnabled() != null) {
            assertFlag(type.getEnabled(), "是否启用");
            patch.setEnabled(type.getEnabled());
        }
        if (type.getSort() != null) {
            patch.setSort(type.getSort());
        }
        return baseMapper.updateById(patch);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int deleteTypes(List<Long> ids) {
        if (CollUtil.isEmpty(ids)) {
            throw new BusinessException("请选择要删除的类型");
        }
        int n = 0;
        for (Long id : ids) {
            JiraIssueType db = requireType(id);
            assertWritableProject(db.getProjectId());
            // 被引用保护：Issue / 字段绑定（spec：字段绑定按「项目 + Issue 类型」）
            Long issueRefs = issueMapper.selectCount(new LambdaQueryWrapper<JiraIssue>()
                    .eq(JiraIssue::getIssueTypeId, id));
            Long bindingRefs = bindingMapper.selectCount(
                    new LambdaQueryWrapper<com.aip.platform.jira.entity.JiraFieldBinding>()
                            .eq(com.aip.platform.jira.entity.JiraFieldBinding::getIssueTypeId, id));
            if (issueRefs != null && issueRefs > 0) {
                throw new BusinessException("类型「" + db.getName() + "」已被 " + issueRefs
                        + " 个 Issue 使用，请改为停用（停用不影响既有 Issue）");
            }
            if (bindingRefs != null && bindingRefs > 0) {
                throw new BusinessException("类型「" + db.getName() + "」被 " + bindingRefs
                        + " 个字段绑定引用，请先在字段管理中解除绑定");
            }
            n += baseMapper.deleteById(id);
        }
        return n;
    }

    // ==================== 私有辅助 ====================

    private JiraProject assertWritableProject(Long projectId) {
        JiraProject project = projectService.requireProject(projectId);
        if (JiraConstants.PROJECT_ARCHIVED.equals(project.getStatus())) {
            throw new BusinessException("项目已归档，无法维护 Issue 类型");
        }
        projectService.assertIssueWritable(projectId);
        return project;
    }

    private JiraIssueType requireType(Long typeId) {
        JiraIssueType type = baseMapper.selectById(typeId);
        if (type == null) {
            throw new BusinessException("Issue 类型不存在或已被删除");
        }
        return type;
    }

    private void assertNameUnique(Long projectId, String name, Long excludeTypeId) {
        Long cnt = baseMapper.selectCount(new LambdaQueryWrapper<JiraIssueType>()
                .eq(JiraIssueType::getProjectId, projectId)
                .eq(JiraIssueType::getName, name)
                .ne(excludeTypeId != null, JiraIssueType::getTypeId, excludeTypeId));
        if (cnt != null && cnt > 0) {
            throw new BusinessException("类型名称已存在：" + name);
        }
    }

    private static void assertFlag(Integer flag, String label) {
        if (flag == null || (flag != 0 && flag != 1)) {
            throw new BusinessException(label + "仅支持 0/1");
        }
    }
}
