package com.aip.platform.jira.service.impl;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import com.aip.platform.common.BusinessException;
import com.aip.platform.jira.JiraConstants;
import com.aip.platform.jira.entity.JiraIssue;
import com.aip.platform.jira.entity.JiraProject;
import com.aip.platform.jira.entity.JiraStatus;
import com.aip.platform.jira.mapper.JiraBoardColumnMapper;
import com.aip.platform.jira.mapper.JiraIssueMapper;
import com.aip.platform.jira.mapper.JiraStatusMapper;
import com.aip.platform.jira.mapper.JiraTransitionMapper;
import com.aip.platform.jira.service.IJiraProjectService;
import com.aip.platform.jira.service.IJiraStatusService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * JIRA 状态维护入口实现（验收缺口 G6）
 *
 * <p>spec：项目维护自己的状态集，名称项目内唯一；类别限 TODO/DOING/DONE
 * （报表与看板按类别聚合）。删除走被引用保护：被 Issue/转迁规则/看板列引用时拒绝。</p>
 */
@Service
@RequiredArgsConstructor
public class JiraStatusServiceImpl extends ServiceImpl<JiraStatusMapper, JiraStatus> implements IJiraStatusService {

    private static final Set<String> CATEGORIES = Set.of(
            JiraConstants.CATEGORY_TODO, JiraConstants.CATEGORY_DOING, JiraConstants.CATEGORY_DONE);

    private final JiraIssueMapper issueMapper;
    private final JiraTransitionMapper transitionMapper;
    private final JiraBoardColumnMapper boardColumnMapper;
    private final IJiraProjectService projectService;

    @Override
    public List<JiraStatus> selectStatuses(Long projectId) {
        if (projectId == null) {
            throw new BusinessException("项目ID不能为空");
        }
        projectService.assertProjectVisible(projectId);
        return list(new LambdaQueryWrapper<JiraStatus>()
                .eq(JiraStatus::getProjectId, projectId)
                .orderByAsc(JiraStatus::getSort)
                .orderByAsc(JiraStatus::getStatusId));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public JiraStatus insertStatus(JiraStatus status) {
        if (status == null || status.getProjectId() == null) {
            throw new BusinessException("所属项目不能为空");
        }
        JiraProject project = assertWritableProject(status.getProjectId());
        String name = StrUtil.trimToEmpty(status.getName());
        if (name.isEmpty()) {
            throw new BusinessException("状态名称不能为空");
        }
        String category = normalizeCategory(status.getCategory());
        assertNameUnique(project.getProjectId(), name, null);
        status.setName(name);
        status.setCategory(category);
        if (status.getSort() == null) {
            Integer maxSort = list(new LambdaQueryWrapper<JiraStatus>()
                            .eq(JiraStatus::getProjectId, project.getProjectId())
                            .orderByDesc(JiraStatus::getSort).last("LIMIT 1"))
                    .stream().findFirst().map(JiraStatus::getSort).orElse(null);
            status.setSort(maxSort == null ? 1 : maxSort + 1);
        }
        save(status);
        return status;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int updateStatus(JiraStatus status) {
        if (status == null || status.getStatusId() == null) {
            throw new BusinessException("状态 ID 不能为空");
        }
        JiraStatus db = requireStatus(status.getStatusId());
        assertWritableProject(db.getProjectId());
        JiraStatus patch = new JiraStatus();
        patch.setStatusId(status.getStatusId());
        if (status.getName() != null) {
            String name = status.getName().trim();
            if (name.isEmpty()) {
                throw new BusinessException("状态名称不能为空");
            }
            if (!name.equals(db.getName())) {
                assertNameUnique(db.getProjectId(), name, status.getStatusId());
            }
            patch.setName(name);
        }
        if (status.getCategory() != null) {
            patch.setCategory(normalizeCategory(status.getCategory()));
        }
        if (status.getSort() != null) {
            patch.setSort(status.getSort());
        }
        return baseMapper.updateById(patch);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int deleteStatuses(List<Long> ids) {
        if (CollUtil.isEmpty(ids)) {
            throw new BusinessException("请选择要删除的状态");
        }
        int n = 0;
        for (Long id : ids) {
            JiraStatus db = requireStatus(id);
            assertWritableProject(db.getProjectId());
            // 被引用保护：Issue 当前状态 / 转迁规则起止 / 看板列映射
            Long issueRefs = issueMapper.selectCount(new LambdaQueryWrapper<JiraIssue>()
                    .eq(JiraIssue::getStatusId, id));
            if (issueRefs != null && issueRefs > 0) {
                throw new BusinessException("状态「" + db.getName() + "」正被 " + issueRefs
                        + " 个 Issue 占用，无法删除");
            }
            Long transitionRefs = transitionMapper.selectCount(
                    new LambdaQueryWrapper<com.aip.platform.jira.entity.JiraTransition>()
                            .eq(com.aip.platform.jira.entity.JiraTransition::getFromStatusId, id)
                            .or()
                            .eq(com.aip.platform.jira.entity.JiraTransition::getToStatusId, id));
            if (transitionRefs != null && transitionRefs > 0) {
                throw new BusinessException("状态「" + db.getName() + "」被 " + transitionRefs
                        + " 条转迁规则引用，请先删除相关规则");
            }
            Long columnRefs = boardColumnMapper.selectCount(
                    new LambdaQueryWrapper<com.aip.platform.jira.entity.JiraBoardColumn>()
                            .eq(com.aip.platform.jira.entity.JiraBoardColumn::getStatusId, id));
            if (columnRefs != null && columnRefs > 0) {
                throw new BusinessException("状态「" + db.getName() + "」被 " + columnRefs
                        + " 个看板列映射，请先调整看板列");
            }
            n += baseMapper.deleteById(id);
        }
        return n;
    }

    // ==================== 私有辅助 ====================

    private static String normalizeCategory(String raw) {
        String category = raw == null ? "" : raw.trim().toUpperCase(Locale.ROOT);
        if (!CATEGORIES.contains(category)) {
            throw new BusinessException("状态类别仅支持 TODO/DOING/DONE");
        }
        return category;
    }

    private JiraProject assertWritableProject(Long projectId) {
        JiraProject project = projectService.requireProject(projectId);
        if (JiraConstants.PROJECT_ARCHIVED.equals(project.getStatus())) {
            throw new BusinessException("项目已归档，无法维护状态");
        }
        projectService.assertIssueWritable(projectId);
        return project;
    }

    private JiraStatus requireStatus(Long statusId) {
        JiraStatus status = baseMapper.selectById(statusId);
        if (status == null) {
            throw new BusinessException("状态不存在或已被删除");
        }
        return status;
    }

    private void assertNameUnique(Long projectId, String name, Long excludeStatusId) {
        Long cnt = baseMapper.selectCount(new LambdaQueryWrapper<JiraStatus>()
                .eq(JiraStatus::getProjectId, projectId)
                .eq(JiraStatus::getName, name)
                .ne(excludeStatusId != null, JiraStatus::getStatusId, excludeStatusId));
        if (cnt != null && cnt > 0) {
            throw new BusinessException("状态名称已存在：" + name);
        }
    }
}
