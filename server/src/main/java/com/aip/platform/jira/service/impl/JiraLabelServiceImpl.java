package com.aip.platform.jira.service.impl;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import com.aip.platform.common.BusinessException;
import com.aip.platform.jira.JiraConstants;
import com.aip.platform.jira.entity.JiraIssue;
import com.aip.platform.jira.entity.JiraLabel;
import com.aip.platform.jira.entity.JiraProject;
import com.aip.platform.jira.mapper.JiraIssueMapper;
import com.aip.platform.jira.mapper.JiraLabelMapper;
import com.aip.platform.jira.service.IJiraLabelService;
import com.aip.platform.jira.service.IJiraProjectService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

/**
 * JIRA 标签维护入口实现（验收缺口 G2）
 *
 * <p>spec 标签管理：项目内名称唯一；标签删除后从所有 Issue 移除，Issue 本身不受影响
 * （label_ids 为逗号分隔 ID 串，逐条解析重建，避免子串误伤）。</p>
 */
@Service
@RequiredArgsConstructor
public class JiraLabelServiceImpl extends ServiceImpl<JiraLabelMapper, JiraLabel> implements IJiraLabelService {

    private final JiraIssueMapper issueMapper;
    private final IJiraProjectService projectService;

    @Override
    public List<JiraLabel> selectLabels(Long projectId) {
        if (projectId == null) {
            throw new BusinessException("项目ID不能为空");
        }
        projectService.assertProjectVisible(projectId);
        return list(new LambdaQueryWrapper<JiraLabel>()
                .eq(JiraLabel::getProjectId, projectId)
                .orderByAsc(JiraLabel::getLabelId));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public JiraLabel insertLabel(JiraLabel label) {
        if (label == null || label.getProjectId() == null) {
            throw new BusinessException("所属项目不能为空");
        }
        JiraProject project = assertWritableProject(label.getProjectId());
        String name = StrUtil.trimToEmpty(label.getName());
        if (name.isEmpty()) {
            throw new BusinessException("标签名称不能为空");
        }
        assertNameUnique(project.getProjectId(), name, null);
        label.setName(name);
        save(label);
        return label;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int updateLabel(JiraLabel label) {
        if (label == null || label.getLabelId() == null) {
            throw new BusinessException("标签 ID 不能为空");
        }
        JiraLabel db = requireLabel(label.getLabelId());
        assertWritableProject(db.getProjectId());
        JiraLabel patch = new JiraLabel();
        patch.setLabelId(label.getLabelId());
        if (label.getName() != null) {
            String name = label.getName().trim();
            if (name.isEmpty()) {
                throw new BusinessException("标签名称不能为空");
            }
            if (!name.equals(db.getName())) {
                assertNameUnique(db.getProjectId(), name, label.getLabelId());
            }
            patch.setName(name);
        }
        patch.setColor(label.getColor());
        return baseMapper.updateById(patch);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int deleteLabels(List<Long> ids) {
        if (CollUtil.isEmpty(ids)) {
            throw new BusinessException("请选择要删除的标签");
        }
        int n = 0;
        for (Long id : ids) {
            JiraLabel db = requireLabel(id);
            assertWritableProject(db.getProjectId());
            removeFromIssues(db.getProjectId(), id);
            n += baseMapper.deleteById(id);
        }
        return n;
    }

    // ==================== 私有辅助 ====================

    /** 从项目内全部 Issue 的 label_ids 中移除该标签 ID（逗号分隔解析重建） */
    private void removeFromIssues(Long projectId, Long labelId) {
        List<JiraIssue> rows = issueMapper.selectList(new LambdaQueryWrapper<JiraIssue>()
                .eq(JiraIssue::getProjectId, projectId)
                .isNotNull(JiraIssue::getLabelIds));
        String target = String.valueOf(labelId);
        for (JiraIssue row : rows) {
            String raw = StrUtil.trimToEmpty(row.getLabelIds());
            if (raw.isEmpty()) {
                continue;
            }
            List<String> keep = new ArrayList<>();
            for (String part : raw.split(",")) {
                String t = part.trim();
                if (!t.isEmpty() && !t.equals(target)) {
                    keep.add(t);
                }
            }
            String joined = String.join(",", keep);
            if (!joined.equals(raw)) {
                // updateById 忽略 null 字段，置空需走 Wrapper set
                issueMapper.update(null, new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<JiraIssue>()
                        .set(JiraIssue::getLabelIds, joined.isEmpty() ? null : joined)
                        .eq(JiraIssue::getIssueId, row.getIssueId()));
            }
        }
    }

    private JiraProject assertWritableProject(Long projectId) {
        JiraProject project = projectService.requireProject(projectId);
        if (JiraConstants.PROJECT_ARCHIVED.equals(project.getStatus())) {
            throw new BusinessException("项目已归档，无法维护标签");
        }
        projectService.assertIssueWritable(projectId);
        return project;
    }

    private JiraLabel requireLabel(Long labelId) {
        JiraLabel label = baseMapper.selectById(labelId);
        if (label == null) {
            throw new BusinessException("标签不存在或已被删除");
        }
        return label;
    }

    private void assertNameUnique(Long projectId, String name, Long excludeLabelId) {
        Long cnt = baseMapper.selectCount(new LambdaQueryWrapper<JiraLabel>()
                .eq(JiraLabel::getProjectId, projectId)
                .eq(JiraLabel::getName, name)
                .ne(excludeLabelId != null, JiraLabel::getLabelId, excludeLabelId));
        if (cnt != null && cnt > 0) {
            throw new BusinessException("标签名称已存在：" + name);
        }
    }
}
