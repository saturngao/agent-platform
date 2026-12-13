package com.aip.platform.jira.service.impl;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import com.aip.platform.common.BusinessException;
import com.aip.platform.jira.JiraConstants;
import com.aip.platform.jira.entity.JiraEpic;
import com.aip.platform.jira.entity.JiraIssue;
import com.aip.platform.jira.entity.JiraProject;
import com.aip.platform.jira.mapper.JiraEpicMapper;
import com.aip.platform.jira.mapper.JiraIssueMapper;
import com.aip.platform.jira.service.IJiraEpicService;
import com.aip.platform.jira.service.IJiraProjectService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;

/**
 * JIRA Epic 维护入口实现（验收缺口 G4）
 *
 * <p>创建/编辑/删除；项目内名称唯一；删除时引用其的 Issue 置空 epic_id
 * （与标签删除语义一致：分组消失，Issue 本身不受影响）。读取侧（面板统计/
 * 路线图分组/Issue 表单下拉）复用既有链路。</p>
 */
@Service
@RequiredArgsConstructor
public class JiraEpicServiceImpl extends ServiceImpl<JiraEpicMapper, JiraEpic> implements IJiraEpicService {

    private final JiraIssueMapper issueMapper;
    private final IJiraProjectService projectService;

    @Override
    public List<JiraEpic> selectEpics(Long projectId) {
        if (projectId == null) {
            throw new BusinessException("项目ID不能为空");
        }
        projectService.assertProjectVisible(projectId);
        return list(new LambdaQueryWrapper<JiraEpic>()
                .eq(JiraEpic::getProjectId, projectId)
                .orderByDesc(JiraEpic::getEpicId));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public JiraEpic insertEpic(JiraEpic epic) {
        if (epic == null || epic.getProjectId() == null) {
            throw new BusinessException("所属项目不能为空");
        }
        JiraProject project = assertWritableProject(epic.getProjectId());
        String name = StrUtil.trimToEmpty(epic.getName());
        if (name.isEmpty()) {
            throw new BusinessException("Epic 名称不能为空");
        }
        assertNameUnique(project.getProjectId(), name, null);
        epic.setName(name);
        if (StrUtil.isBlank(epic.getStatus())) {
            epic.setStatus("OPEN");
        }
        if (epic.getDone() == null) {
            epic.setDone(0);
        }
        save(epic);
        return epic;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int updateEpic(JiraEpic epic) {
        if (epic == null || epic.getEpicId() == null) {
            throw new BusinessException("Epic ID 不能为空");
        }
        JiraEpic db = requireEpic(epic.getEpicId());
        assertWritableProject(db.getProjectId());
        JiraEpic patch = new JiraEpic();
        patch.setEpicId(epic.getEpicId());
        if (epic.getName() != null) {
            String name = epic.getName().trim();
            if (name.isEmpty()) {
                throw new BusinessException("Epic 名称不能为空");
            }
            if (!name.equals(db.getName())) {
                assertNameUnique(db.getProjectId(), name, epic.getEpicId());
            }
            patch.setName(name);
        }
        patch.setColor(epic.getColor());
        if (epic.getStatus() != null) {
            String status = epic.getStatus().trim().toUpperCase(Locale.ROOT);
            if (!"OPEN".equals(status) && !"CLOSED".equals(status)) {
                throw new BusinessException("Epic 状态仅支持 OPEN/CLOSED");
            }
            patch.setStatus(status);
        }
        if (epic.getDone() != null) {
            if (epic.getDone() != 0 && epic.getDone() != 1) {
                throw new BusinessException("完成标记仅支持 0/1");
            }
            patch.setDone(epic.getDone());
        }
        return baseMapper.updateById(patch);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int deleteEpics(List<Long> ids) {
        if (CollUtil.isEmpty(ids)) {
            throw new BusinessException("请选择要删除的 Epic");
        }
        int n = 0;
        for (Long id : ids) {
            JiraEpic db = requireEpic(id);
            assertWritableProject(db.getProjectId());
            // 引用其的 Issue 置空 epic_id（分组消失，Issue 不受影响，统计归入"无 Epic"）
            issueMapper.update(null, new LambdaUpdateWrapper<JiraIssue>()
                    .set(JiraIssue::getEpicId, null)
                    .eq(JiraIssue::getEpicId, id));
            n += baseMapper.deleteById(id);
        }
        return n;
    }

    // ==================== 私有辅助 ====================

    private JiraProject assertWritableProject(Long projectId) {
        JiraProject project = projectService.requireProject(projectId);
        if (JiraConstants.PROJECT_ARCHIVED.equals(project.getStatus())) {
            throw new BusinessException("项目已归档，无法维护 Epic");
        }
        projectService.assertIssueWritable(projectId);
        return project;
    }

    private JiraEpic requireEpic(Long epicId) {
        JiraEpic epic = baseMapper.selectById(epicId);
        if (epic == null) {
            throw new BusinessException("Epic 不存在或已被删除");
        }
        return epic;
    }

    private void assertNameUnique(Long projectId, String name, Long excludeEpicId) {
        Long cnt = baseMapper.selectCount(new LambdaQueryWrapper<JiraEpic>()
                .eq(JiraEpic::getProjectId, projectId)
                .eq(JiraEpic::getName, name)
                .ne(excludeEpicId != null, JiraEpic::getEpicId, excludeEpicId));
        if (cnt != null && cnt > 0) {
            throw new BusinessException("Epic 名称已存在：" + name);
        }
    }
}
