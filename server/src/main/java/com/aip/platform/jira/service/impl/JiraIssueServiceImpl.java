package com.aip.platform.jira.service.impl;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import com.aip.platform.common.BusinessException;
import com.aip.platform.common.PageQuery;
import com.aip.platform.common.PageResult;
import com.aip.platform.common.SecurityUtils;
import com.aip.platform.jira.JiraConstants;
import com.aip.platform.jira.automation.JiraAutomationService;
import com.aip.platform.jira.automation.JiraChangeHistoryService;
import com.aip.platform.jira.automation.JiraTransitionService;
import com.aip.platform.jira.automation.JiraWebhookService;
import com.aip.platform.jira.entity.JiraComponent;
import com.aip.platform.jira.entity.JiraEpic;
import com.aip.platform.jira.entity.JiraIssue;
import com.aip.platform.jira.entity.JiraIssueType;
import com.aip.platform.jira.entity.JiraLabel;
import com.aip.platform.jira.entity.JiraProject;
import com.aip.platform.jira.entity.JiraStatus;
import com.aip.platform.jira.entity.JiraTransition;
import com.aip.platform.jira.mapper.JiraComponentMapper;
import com.aip.platform.jira.mapper.JiraEpicMapper;
import com.aip.platform.jira.mapper.JiraIssueMapper;
import com.aip.platform.jira.mapper.JiraIssueTypeMapper;
import com.aip.platform.jira.mapper.JiraLabelMapper;
import com.aip.platform.jira.mapper.JiraProjectMapper;
import com.aip.platform.jira.mapper.JiraStatusMapper;
import com.aip.platform.jira.notify.JiraNotifyService;
import com.aip.platform.jira.service.IJiraFieldService;
import com.aip.platform.jira.service.IJiraIssueLinkService;
import com.aip.platform.jira.service.IJiraIssueService;
import com.aip.platform.jira.service.IJiraProjectService;
import com.aip.platform.jira.service.IJiraVersionService;
import com.aip.platform.jira.service.IJiraWatcherService;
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

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * JIRA Issue 业务实现
 *
 * <p>数据权限：超管可见全部；项目管理员/成员可见所属项目；非成员仅可见被指派给自己的 Issue。
 * 过滤在 {@link JiraIssueMapper#ISSUE_CONDITIONS} 的 {@code <if test="!isAdmin">} 分支完成。</p>
 */
@Service
@RequiredArgsConstructor
public class JiraIssueServiceImpl extends ServiceImpl<JiraIssueMapper, JiraIssue> implements IJiraIssueService {

    private final JiraProjectMapper projectMapper;
    private final JiraIssueTypeMapper typeMapper;
    private final JiraStatusMapper statusMapper;
    private final JiraEpicMapper epicMapper;
    private final JiraComponentMapper componentMapper;
    private final JiraLabelMapper labelMapper;
    private final IJiraProjectService projectService;
    private final IJiraFieldService fieldService;
    private final ISysUserService userService;
    private final IJiraWatcherService watcherService;
    private final JiraNotifyService notifyService;
    private final JiraTransitionService transitionService;
    private final JiraChangeHistoryService historyService;
    private final JiraAutomationService automationService;
    private final JiraWebhookService webhookService;
    private final IJiraVersionService versionService;
    private final com.aip.platform.jira.work.JiraWorkBridgeService workBridge;
    private final IJiraIssueLinkService issueLinkService;

    @Override
    public PageResult<JiraIssue> selectPage(PageQuery query, JiraIssue q) {
        JiraIssue condition = q == null ? new JiraIssue() : q;
        if (condition.getPriority() != null) {
            condition.setPriority(condition.getPriority().trim().toUpperCase(Locale.ROOT));
        }
        boolean admin = SecurityUtils.isSuperAdmin();
        Long userId = SecurityUtils.getUserId();

        List<JiraIssue> rows;
        long total;
        long pageNum;
        long pageSize;
        if (PageParam.isNoPaging(query)) {
            rows = baseMapper.selectIssueList(condition, admin, userId);
            fillLabelNames(rows);
            return PageResult.page(rows, 1, Math.max(rows.size(), 1));
        }
        IPage<JiraIssue> page = new Page<>(query.getPageNum(), query.getPageSize());
        IPage<JiraIssue> result = baseMapper.selectIssuePage(page, condition, admin, userId);
        rows = result.getRecords();
        total = result.getTotal();
        pageNum = result.getCurrent();
        pageSize = result.getSize();
        fillLabelNames(rows);
        return PageResult.of(rows, total, pageNum, pageSize);
    }

    @Override
    public List<JiraIssue> selectList(JiraIssue q) {
        JiraIssue condition = q == null ? new JiraIssue() : q;
        List<JiraIssue> rows = baseMapper.selectIssueList(condition,
                SecurityUtils.isSuperAdmin(), SecurityUtils.getUserId());
        fillLabelNames(rows);
        return rows;
    }

    @Override
    public JiraIssue selectById(Long issueId) {
        JiraIssue issue = requireIssue(issueId);
        // 子任务
        JiraIssue cq = new JiraIssue();
        cq.setParentId(issueId);
        List<JiraIssue> children = baseMapper.selectIssueList(cq,
                SecurityUtils.isSuperAdmin(), SecurityUtils.getUserId());
        issue.setChildren(children);
        List<JiraIssue> all = new ArrayList<>(children);
        all.add(issue);
        fillLabelNames(all);
        // 自定义字段值回显（含停用字段历史值与展示值解析）
        issue.setFieldValues(fieldService.resolveIssueValues(issueId));
        // 关联工作任务摘要（标题/状态/负责人，只读单向引用）
        workBridge.fillTaskSummary(issue);
        // Issue 间关联（双向展示：发起 + 被指向；对端不可见时服务端过滤）
        issue.setLinks(issueLinkService.selectLinksForIssue(issueId));
        return issue;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public JiraIssue insertIssue(JiraIssue issue) {
        if (issue == null || issue.getProjectId() == null) {
            throw new BusinessException("所属项目不能为空");
        }
        JiraValidators.assertTitle(issue.getTitle());

        JiraProject project = projectService.requireProject(issue.getProjectId());
        if (JiraConstants.PROJECT_ARCHIVED.equals(project.getStatus())) {
            throw new BusinessException("项目已归档，无法创建 Issue");
        }
        projectService.assertIssueWritable(issue.getProjectId());

        // 类型校验：属于项目且启用
        JiraIssueType type = requireType(issue.getIssueTypeId(), project.getProjectId());
        if (type.getEnabled() == null || type.getEnabled() != 1) {
            throw new BusinessException("该 Issue 类型已停用");
        }

        // 版本关联校验：存在/同项目/未归档；修复版本不允许指向已发布版本（任务组 8.2）
        versionService.assertVersionReferences(project.getProjectId(),
                issue.getFixVersionIds(), issue.getAffectedVersionIds(), null);

        // 父级校验：同项目 + 两层深度 + 父类型支持子任务
        if (issue.getParentId() != null && issue.getParentId() > 0) {
            JiraIssue parent = baseMapper.selectById(issue.getParentId());
            if (parent == null || !parent.getProjectId().equals(project.getProjectId())) {
                throw new BusinessException("父 Issue 不存在");
            }
            if (parent.getIssueId().equals(issue.getIssueId())) {
                throw new BusinessException("父 Issue 不能是自己");
            }
            JiraValidators.assertSubtaskDepth(parent);
            JiraIssueType parentType = typeMapper.selectById(parent.getIssueTypeId());
            if (parentType == null || parentType.getEnableSubtask() == null
                    || parentType.getEnableSubtask() != 1) {
                throw new BusinessException("父 Issue 的类型不支持子任务");
            }
        } else {
            issue.setParentId(0L);
        }

        // 标签去重：label_ids 逗号分隔，重复 id 仅保留一份（spec 标签管理）
        issue.setLabelIds(normalizeLabelIds(issue.getLabelIds()));

        // 经办人：组件默认经办人兜底 + 姓名冗余
        if (issue.getAssigneeId() == null && issue.getComponentId() != null) {
            JiraComponent component = componentMapper.selectById(issue.getComponentId());
            if (component != null) {
                issue.setAssigneeId(component.getDefaultAssigneeId());
            }
        }
        resolveAssigneeName(issue);

        // 报告人 = 当前登录人
        issue.setReporterId(SecurityUtils.getUserId());
        if (StrUtil.isBlank(issue.getPriority())) {
            issue.setPriority(JiraConstants.DEFAULT_PRIORITY);
        }
        issue.setPriority(issue.getPriority().trim().toUpperCase(Locale.ROOT));

        // 默认状态：项目第一个「待办」类别的状态
        JiraStatus defaultStatus = statusMapper.selectOne(new LambdaQueryWrapper<JiraStatus>()
                .eq(JiraStatus::getProjectId, project.getProjectId())
                .eq(JiraStatus::getCategory, JiraConstants.CATEGORY_TODO)
                .orderByAsc(JiraStatus::getSort)
                .last("LIMIT 1"));
        if (defaultStatus == null) {
            throw new BusinessException("项目尚未初始化状态，无法创建 Issue");
        }
        issue.setStatusId(defaultStatus.getStatusId());

        // 编号：原子自增（LAST_INSERT_ID 与自增同连接/同事务）
        int updated = projectMapper.increaseIssueSeq(project.getProjectId());
        if (updated != 1) {
            throw new BusinessException("Issue 编号生成失败");
        }
        Long seq = projectMapper.selectLastInsertId();
        issue.setIssueNo(JiraValidators.buildIssueNo(project.getProjectKey(), seq));

        // Backlog 尾部追加
        Double maxRank = baseMapper.selectMaxBacklogRank(project.getProjectId());
        issue.setBacklogRank((maxRank == null ? 0 : maxRank) + JiraConstants.RANK_GAP);

        // 剩余工时缺省取预估（独立字段，后续可单独调整；登记时自动扣减）
        if (issue.getRemainingHours() == null && issue.getEstimateHours() != null) {
            issue.setRemainingHours(issue.getEstimateHours());
        }
        // work_task_id 仅经桥接接口关联（单关联上限校验在那侧）
        issue.setWorkTaskId(null);

        baseMapper.insert(issue);

        // 自定义字段值：必填校验、默认值应用、类型校验（design D7）
        fieldService.saveIssueValues(issue.getIssueId(), issue.getProjectId(),
                issue.getIssueTypeId(), issue.getFieldValues());

        // 报告人与经办人自动关注（spec collaboration）；指派产生通知
        watcherService.autoWatch(issue.getIssueId(), issue.getReporterId());
        watcherService.autoWatch(issue.getIssueId(), issue.getAssigneeId());
        if (issue.getAssigneeId() != null && !issue.getAssigneeId().equals(issue.getReporterId())) {
            notifyService.notifyAssigned(issue);
        }
        // 自动化 CREATED 触发 + webhook 事件推送（异步）
        try {
            automationService.fireCreated(issue);
            webhookService.dispatchIssueEvent(issue.getProjectId(),
                    JiraConstants.TRIGGER_CREATED, issue, "创建 Issue");
        } catch (Exception e) {
            // 触发失败不影响创建本身
        }
        return issue;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int updateIssue(JiraIssue issue) {
        if (issue == null || issue.getIssueId() == null) {
            throw new BusinessException("Issue ID 不能为空");
        }
        JiraIssue db = requireIssue(issue.getIssueId());
        if (StrUtil.isNotBlank(issue.getTitle())) {
            JiraValidators.assertTitle(issue.getTitle());
        }
        // 工时字段校验（预估 0.5 步进、剩余 ≥0，DECIMAL(6,1)）
        JiraValidators.assertEstimateHours(issue.getEstimateHours());
        JiraValidators.assertEstimateHours(issue.getRemainingHours());
        if (issue.getTitle() != null && issue.getTitle().trim().isEmpty()) {
            throw new BusinessException("Issue 标题不能为空");
        }
        if (issue.getProjectId() != null && !issue.getProjectId().equals(db.getProjectId())) {
            throw new BusinessException("暂不支持移动到其他项目");
        }
        JiraProject project = projectService.requireProject(db.getProjectId());
        if (JiraConstants.PROJECT_ARCHIVED.equals(project.getStatus())) {
            throw new BusinessException("项目已归档，无法编辑 Issue");
        }
        projectService.assertIssueWritable(db.getProjectId());

        if (issue.getIssueTypeId() != null && !issue.getIssueTypeId().equals(db.getIssueTypeId())) {
            requireType(issue.getIssueTypeId(), db.getProjectId());
        }
        // 版本关联校验：存在/同项目/未归档；已发布版本不可新增为修复版本（存量引用放行）
        versionService.assertVersionReferences(db.getProjectId(),
                issue.getFixVersionIds(), issue.getAffectedVersionIds(), db.getFixVersionIds());
        if (issue.getParentId() != null && issue.getParentId() > 0) {
            JiraIssue parent = baseMapper.selectById(issue.getParentId());
            if (parent == null || !parent.getProjectId().equals(db.getProjectId())) {
                throw new BusinessException("父 Issue 不存在");
            }
            if (parent.getIssueId().equals(issue.getIssueId())) {
                throw new BusinessException("父 Issue 不能是自己");
            }
            JiraValidators.assertSubtaskDepth(parent);
        }
        if (StrUtil.isNotBlank(issue.getPriority())) {
            issue.setPriority(issue.getPriority().trim().toUpperCase(Locale.ROOT));
        }
        // 标签去重：label_ids 逗号分隔，重复 id 仅保留一份（spec 标签管理）
        issue.setLabelIds(normalizeLabelIds(issue.getLabelIds()));
        resolveAssigneeName(issue);

        // ==================== 转迁校验链（任务组 7：规则存在→角色→条件→必填） ====================
        boolean statusChanged = issue.getStatusId() != null
                && !issue.getStatusId().equals(db.getStatusId());
        String source = StrUtil.blankToDefault(issue.getChangeSource(), JiraConstants.SOURCE_LIST);
        boolean fromAutomation = JiraConstants.SOURCE_AUTOMATION.equals(source);
        JiraTransition rule = null;
        if (statusChanged) {
            JiraIssue effective = effectiveOf(db, issue);
            rule = transitionService.checkTransition(db.getProjectId(), db.getStatusId(),
                    issue.getStatusId(), effective);
        }

        // 工时字段校验（预估 0.5 步进、剩余 ≥0，DECIMAL(6,1)）
        JiraValidators.assertEstimateHours(issue.getEstimateHours());
        JiraValidators.assertEstimateHours(issue.getRemainingHours());

        // 编号与项目不参与更新；work_task_id 仅经桥接接口关联/解绑（单关联上限校验在那侧）
        issue.setIssueNo(null);
        issue.setProjectId(null);
        issue.setWorkTaskId(null);
        int rows = baseMapper.updateById(issue);

        // 自定义字段值：未提交的保持现值，提交的覆盖（必填/类型校验按新类型绑定）
        Long effectiveTypeId = issue.getIssueTypeId() != null ? issue.getIssueTypeId() : db.getIssueTypeId();
        List<com.aip.platform.jira.vo.JiraFieldValueVO> customBefore = null;
        if (issue.getFieldValues() != null && !issue.getFieldValues().isEmpty()) {
            customBefore = fieldService.resolveIssueValues(db.getIssueId());
        }
        fieldService.saveIssueValues(db.getIssueId(), db.getProjectId(), effectiveTypeId,
                issue.getFieldValues());

        // 字段级变更留痕（含状态/经办人/优先级/标题/描述/标签/组件/Epic/Sprint/版本/自定义字段）
        historyService.recordIssueChanges(db, issue, customBefore, source);

        // 协作联动：指派变更 → 新经办人自动关注 + 指派通知；状态变更 → 转迁通知（关注者+直接相关人）
        boolean assigneeChanged = issue.getAssigneeId() != null
                && !issue.getAssigneeId().equals(db.getAssigneeId());
        if (assigneeChanged) {
            watcherService.autoWatch(db.getIssueId(), issue.getAssigneeId());
            JiraIssue effective = loadEffective(db, issue);
            notifyService.notifyAssigned(effective);
        }
        String fromName = null;
        String toName = null;
        if (statusChanged) {
            fromName = statusName(db.getStatusId());
            toName = statusName(issue.getStatusId());
            // 批量转迁由批量入口统一聚合同知（spec：批量事件一条聚合通知）
            if (!JiraConstants.SOURCE_BULK.equals(source)) {
                notifyService.notifyTransitioned(db, fromName, toName);
            }
        }

        // ==================== 自动化 / webhook / 工作流触发（AUTOMATION 来源不再触发自动化，防环路） ====================
        if (!fromAutomation) {
            if (assigneeChanged) {
                JiraIssue effective = loadEffective(db, issue);
                automationService.fireAssigned(effective);
            }
            if (statusChanged) {
                automationService.fireTransitioned(db, fromName, toName);
            }
        }
        if (assigneeChanged) {
            JiraIssue effective = loadEffective(db, issue);
            webhookService.dispatchIssueEvent(db.getProjectId(),
                    JiraConstants.TRIGGER_ASSIGNED, effective, "指派给 " + effective.getAssigneeName());
        }
        if (statusChanged) {
            webhookService.dispatchIssueEvent(db.getProjectId(), JiraConstants.TRIGGER_TRANSITIONED,
                    db, fromName + " → " + toName + "（" + JiraConstants.SOURCE_LABELS.getOrDefault(source, source) + "）");
            // 转迁成功后异步触发绑定的工作流（bizNo=JIRA-ISSUE-{id}；失败仅记通知不回滚转迁）
            transitionService.triggerWorkflowAsync(db, rule, toName);
        }
        return rows;
    }

    /** 合并编辑后的完整有效视图（db 为库中现值，patch 为本次提交的非空字段） */
    private JiraIssue effectiveOf(JiraIssue db, JiraIssue patch) {
        JiraIssue e = new JiraIssue();
        e.setIssueId(db.getIssueId());
        e.setIssueNo(db.getIssueNo());
        e.setProjectId(db.getProjectId());
        e.setIssueTypeId(patch.getIssueTypeId() != null ? patch.getIssueTypeId() : db.getIssueTypeId());
        e.setStatusId(patch.getStatusId() != null ? patch.getStatusId() : db.getStatusId());
        e.setTitle(patch.getTitle() != null ? patch.getTitle() : db.getTitle());
        e.setDescription(patch.getDescription() != null ? patch.getDescription() : db.getDescription());
        e.setEpicId(patch.getEpicId() != null ? patch.getEpicId() : db.getEpicId());
        e.setAssigneeId(patch.getAssigneeId() != null ? patch.getAssigneeId() : db.getAssigneeId());
        e.setAssigneeName(patch.getAssigneeName() != null ? patch.getAssigneeName() : db.getAssigneeName());
        e.setPriority(patch.getPriority() != null ? patch.getPriority() : db.getPriority());
        e.setLabelIds(patch.getLabelIds() != null ? patch.getLabelIds() : db.getLabelIds());
        e.setComponentId(patch.getComponentId() != null ? patch.getComponentId() : db.getComponentId());
        e.setSprintId(patch.getSprintId() != null ? patch.getSprintId() : db.getSprintId());
        e.setFixVersionIds(patch.getFixVersionIds() != null ? patch.getFixVersionIds() : db.getFixVersionIds());
        e.setAffectedVersionIds(patch.getAffectedVersionIds() != null ? patch.getAffectedVersionIds() : db.getAffectedVersionIds());
        e.setDueDate(patch.getDueDate() != null ? patch.getDueDate() : db.getDueDate());
        e.setStartDate(patch.getStartDate() != null ? patch.getStartDate() : db.getStartDate());
        e.setEstimateHours(patch.getEstimateHours() != null ? patch.getEstimateHours() : db.getEstimateHours());
        // 展示值（条件表达式取值口径）
        e.setStatusName(db.getStatusName());
        e.setTypeName(db.getTypeName());
        e.setReporterName(db.getReporterName());
        e.setEpicName(db.getEpicName());
        e.setComponentName(db.getComponentName());
        // 转迁提交补填的自定义字段值（必填字段校验用）
        e.setFieldValues(patch.getFieldValues());
        return e;
    }

    /**
     * 批量转迁（列表批量按钮）：逐个走完整校验链（规则/角色/条件/必填），任一失败整体回滚；
     * 成功后仅发一条聚合并转迁通知（batch_ids 列出涉及编号，spec 通知聚合场景）。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public int transitionIssues(List<Long> issueIds, Long toStatusId) {
        if (CollUtil.isEmpty(issueIds)) {
            throw new BusinessException("请选择要转迁的 Issue");
        }
        if (toStatusId == null) {
            throw new BusinessException("目标状态不能为空");
        }
        List<JiraIssue> affected = new ArrayList<>();
        String fromName = null;
        String toName = null;
        for (Long issueId : issueIds) {
            JiraIssue db = requireIssue(issueId);
            if (toStatusId.equals(db.getStatusId())) {
                throw new BusinessException("「" + db.getIssueNo() + "」已处于目标状态");
            }
            JiraIssue patch = new JiraIssue();
            patch.setIssueId(issueId);
            patch.setStatusId(toStatusId);
            patch.setChangeSource(JiraConstants.SOURCE_BULK);
            updateIssue(patch);
            affected.add(db);
            String f = statusName(db.getStatusId());
            if (fromName == null) {
                fromName = f;
            } else if (fromName != null && !fromName.equals(f)) {
                fromName = "-";
            }
            toName = statusName(toStatusId);
        }
        if (!affected.isEmpty()) {
            notifyService.notifyTransitionBatch(affected, fromName, StrUtil.blankToDefault(toName, "-"));
        }
        return affected.size();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int deleteIssues(List<Long> ids) {
        if (CollUtil.isEmpty(ids)) {
            throw new BusinessException("请选择要删除的 Issue");
        }
        int n = 0;
        for (Long id : ids) {
            requireIssue(id);
            // 级联逻辑删除子任务
            baseMapper.deleteChildren(id);
            // 级联逻辑删除 Issue 间关联（阻塞/重复/关联）
            issueLinkService.deleteLinksByIssue(id);
            n += baseMapper.deleteById(id);
        }
        return n;
    }

    @Override
    public Map<String, Object> selectStat(Long projectId) {
        List<Map<String, Object>> rows = baseMapper.selectCategoryStat(projectId,
                SecurityUtils.isSuperAdmin(), SecurityUtils.getUserId());
        Map<String, Object> stat = new LinkedHashMap<>();
        stat.put("total", 0L);
        stat.put(JiraConstants.CATEGORY_TODO, 0L);
        stat.put(JiraConstants.CATEGORY_DOING, 0L);
        stat.put(JiraConstants.CATEGORY_DONE, 0L);
        long total = 0;
        for (Map<String, Object> row : rows) {
            String category = String.valueOf(row.get("category"));
            long cnt = ((Number) row.get("cnt")).longValue();
            stat.put(category, cnt);
            total += cnt;
        }
        stat.put("total", total);
        return stat;
    }

    @Override
    public Map<String, Object> selectOptions(Long projectId) {
        projectService.assertProjectVisible(projectId);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("types", typeMapper.selectList(new LambdaQueryWrapper<JiraIssueType>()
                .eq(JiraIssueType::getProjectId, projectId)
                .eq(JiraIssueType::getEnabled, 1)
                .orderByAsc(JiraIssueType::getSort)));
        data.put("statuses", statusMapper.selectList(new LambdaQueryWrapper<JiraStatus>()
                .eq(JiraStatus::getProjectId, projectId)
                .orderByAsc(JiraStatus::getSort)));
        data.put("labels", labelMapper.selectList(new LambdaQueryWrapper<JiraLabel>()
                .eq(JiraLabel::getProjectId, projectId)
                .orderByAsc(JiraLabel::getLabelId)));
        data.put("epics", epicMapper.selectList(new LambdaQueryWrapper<JiraEpic>()
                .eq(JiraEpic::getProjectId, projectId)
                .orderByDesc(JiraEpic::getEpicId)));
        data.put("components", componentMapper.selectList(new LambdaQueryWrapper<JiraComponent>()
                .eq(JiraComponent::getProjectId, projectId)
                .orderByAsc(JiraComponent::getComponentId)));
        // 版本（下拉用，归档隐藏；spec：归档版本不在版本下拉中）
        data.put("versions", versionService.selectVersions(projectId, false));
        return data;
    }

    // ==================== 私有辅助 ====================

    /** 合并编辑后的有效视图（db 为库中现值，patch 为本次提交的非空字段） */
    private JiraIssue loadEffective(JiraIssue db, JiraIssue patch) {
        JiraIssue effective = new JiraIssue();
        effective.setIssueId(db.getIssueId());
        effective.setIssueNo(db.getIssueNo());
        effective.setProjectId(db.getProjectId());
        effective.setTitle(db.getTitle());
        effective.setReporterId(db.getReporterId());
        effective.setAssigneeId(patch.getAssigneeId() != null ? patch.getAssigneeId() : db.getAssigneeId());
        effective.setAssigneeName(patch.getAssigneeName() != null ? patch.getAssigneeName() : db.getAssigneeName());
        return effective;
    }

    /** 状态名（通知文案用） */
    private String statusName(Long statusId) {
        if (statusId == null) {
            return null;
        }
        JiraStatus status = statusMapper.selectById(statusId);
        return status == null ? null : status.getName();
    }

    private JiraIssue requireIssue(Long issueId) {
        if (issueId == null) {
            throw new BusinessException("Issue ID 不能为空");
        }
        JiraIssue q = new JiraIssue();
        q.setIssueId(issueId);
        List<JiraIssue> rows = baseMapper.selectIssueList(q,
                SecurityUtils.isSuperAdmin(), SecurityUtils.getUserId());
        if (rows.isEmpty()) {
            throw new BusinessException("Issue 不存在或已被删除");
        }
        return rows.get(0);
    }

    private JiraIssueType requireType(Long typeId, Long projectId) {
        if (typeId == null) {
            throw new BusinessException("Issue 类型不能为空");
        }
        JiraIssueType type = typeMapper.selectById(typeId);
        if (type == null || !type.getProjectId().equals(projectId)) {
            throw new BusinessException("Issue 类型不存在或不属于该项目");
        }
        return type;
    }

    /** 经办人存在性校验 + 姓名冗余（仅当传入 assigneeId 时） */
    private void resolveAssigneeName(JiraIssue issue) {
        if (issue.getAssigneeId() == null) {
            issue.setAssigneeName(null);
            return;
        }
        User user = userService.selectUserById(issue.getAssigneeId());
        if (user == null) {
            throw new BusinessException("经办人不存在");
        }
        issue.setAssigneeName(StrUtil.isBlank(user.getNickname()) ? user.getUsername() : user.getNickname());
    }

    /** 标签去重：label_ids 逗号分隔，重复 id 仅保留一份（spec 标签管理：标签仅保留一份） */
    private static String normalizeLabelIds(String labelIds) {
        if (StrUtil.isBlank(labelIds)) {
            return labelIds;
        }
        String joined = java.util.Arrays.stream(labelIds.split(","))
                .map(String::trim).filter(s -> !s.isEmpty())
                .distinct()
                .collect(Collectors.joining(","));
        return joined.isEmpty() ? null : joined;
    }

    /** 批量回填标签名（label_ids 逗号分隔 → 名称逗号分隔） */
    private void fillLabelNames(List<JiraIssue> rows) {
        if (CollUtil.isEmpty(rows)) {
            return;
        }
        List<Long> labelIds = new ArrayList<>();
        for (JiraIssue row : rows) {
            if (StrUtil.isNotBlank(row.getLabelIds())) {
                for (String s : row.getLabelIds().split(",")) {
                    String t = s.trim();
                    if (!t.isEmpty()) {
                        try {
                            labelIds.add(Long.valueOf(t));
                        } catch (NumberFormatException ignored) {
                            // 非法 ID 忽略
                        }
                    }
                }
            }
        }
        if (labelIds.isEmpty()) {
            return;
        }
        Map<Long, String> nameMap = labelMapper.selectBatchIds(labelIds).stream()
                .collect(Collectors.toMap(JiraLabel::getLabelId, JiraLabel::getName, (a, b) -> a));
        for (JiraIssue row : rows) {
            if (StrUtil.isNotBlank(row.getLabelIds())) {
                String names = java.util.Arrays.stream(row.getLabelIds().split(","))
                        .map(String::trim)
                        .filter(t -> !t.isEmpty())
                        .map(t -> {
                            try {
                                return nameMap.getOrDefault(Long.valueOf(t), t);
                            } catch (NumberFormatException e) {
                                return t;
                            }
                        })
                        .collect(Collectors.joining(","));
                row.setLabelNames(names);
            }
        }
    }
}
