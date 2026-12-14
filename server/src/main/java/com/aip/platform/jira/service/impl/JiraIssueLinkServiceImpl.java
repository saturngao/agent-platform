package com.aip.platform.jira.service.impl;

import cn.hutool.core.util.StrUtil;
import com.aip.platform.common.BusinessException;
import com.aip.platform.common.SecurityUtils;
import com.aip.platform.jira.JiraConstants;
import com.aip.platform.jira.automation.JiraChangeHistoryService;
import com.aip.platform.jira.entity.JiraIssue;
import com.aip.platform.jira.entity.JiraIssueLink;
import com.aip.platform.jira.entity.JiraProject;
import com.aip.platform.jira.mapper.JiraIssueLinkMapper;
import com.aip.platform.jira.mapper.JiraIssueMapper;
import com.aip.platform.jira.service.IJiraIssueLinkService;
import com.aip.platform.jira.service.IJiraProjectService;
import com.aip.platform.jira.vo.JiraIssueLinkVO;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * JIRA Issue 关联实现（验收缺口 G1：阻塞/重复/关联，双向展示）
 *
 * <p>spec Issue 关联：有向关联（BLOCKS/DUPLICATES/RELATES）；「阻塞」在详情页双向展示
 * （A 阻塞 B 时，B 显示被 A 阻塞）；同一对 Issue 重复建立同类型关联被拒绝。
 * DUPLICATES/RELATES 语义对称，反向同类型也视为重复；BLOCKS 有向，反向为不同关联。
 * 数据权限：对端 Issue 不可见时该条关联不出现在详情里（服务端过滤）。</p>
 */
@Service
@RequiredArgsConstructor
public class JiraIssueLinkServiceImpl extends ServiceImpl<JiraIssueLinkMapper, JiraIssueLink>
        implements IJiraIssueLinkService {

    private static final Set<String> LINK_TYPES = Set.of(
            JiraConstants.LINK_BLOCKS, JiraConstants.LINK_DUPLICATES, JiraConstants.LINK_RELATES);

    /** 语义对称的关联类型（反向同类型视为重复） */
    private static final Set<String> SYMMETRIC_TYPES = Set.of(
            JiraConstants.LINK_DUPLICATES, JiraConstants.LINK_RELATES);

    private final JiraIssueMapper issueMapper;
    private final IJiraProjectService projectService;
    private final JiraChangeHistoryService historyService;

    @Override
    public List<JiraIssueLinkVO> selectLinksForIssue(Long issueId) {
        if (issueId == null) {
            throw new BusinessException("Issue ID 不能为空");
        }
        List<JiraIssueLink> links = list(new LambdaQueryWrapper<JiraIssueLink>()
                .and(w -> w.eq(JiraIssueLink::getFromIssueId, issueId)
                        .or().eq(JiraIssueLink::getToIssueId, issueId))
                .orderByDesc(JiraIssueLink::getLinkId));
        if (links.isEmpty()) {
            return List.of();
        }
        // 对端 Issue 批量取（走数据权限过滤的查询链路，不可见即不展示）
        boolean admin = SecurityUtils.isSuperAdmin();
        Long userId = SecurityUtils.getUserId();
        Map<Long, JiraIssue> visible = new LinkedHashMap<>();
        for (JiraIssueLink link : links) {
            Long otherId = link.getFromIssueId().equals(issueId) ? link.getToIssueId() : link.getFromIssueId();
            if (otherId != null && !visible.containsKey(otherId)) {
                JiraIssue q = new JiraIssue();
                q.setIssueId(otherId);
                List<JiraIssue> rows = issueMapper.selectIssueList(q, admin, userId);
                if (!rows.isEmpty()) {
                    visible.put(otherId, rows.get(0));
                }
            }
        }
        List<JiraIssueLinkVO> result = new ArrayList<>();
        for (JiraIssueLink link : links) {
            boolean out = link.getFromIssueId().equals(issueId);
            Long otherId = out ? link.getToIssueId() : link.getFromIssueId();
            JiraIssue other = visible.get(otherId);
            if (other == null) {
                continue;
            }
            JiraIssueLinkVO vo = new JiraIssueLinkVO();
            vo.setLinkId(link.getLinkId());
            vo.setLinkType(link.getLinkType());
            vo.setDirection(out ? "OUT" : "IN");
            vo.setIssueId(other.getIssueId());
            vo.setIssueNo(other.getIssueNo());
            vo.setTitle(other.getTitle());
            vo.setTypeName(other.getTypeName());
            vo.setStatusId(other.getStatusId());
            vo.setStatusName(other.getStatusName());
            vo.setStatusCategory(other.getStatusCategory());
            vo.setAssigneeName(other.getAssigneeName());
            result.add(vo);
        }
        return result;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public JiraIssueLink insertLink(Long fromIssueId, Long toIssueId, String linkType) {
        String type = normalizeType(linkType);
        if (fromIssueId == null || toIssueId == null) {
            throw new BusinessException("关联双方 Issue 不能为空");
        }
        if (fromIssueId.equals(toIssueId)) {
            throw new BusinessException("不能与自己建立关联");
        }
        JiraIssue from = requireVisibleIssue(fromIssueId);
        JiraIssue to = requireVisibleIssue(toIssueId);
        if (!from.getProjectId().equals(to.getProjectId())) {
            throw new BusinessException("仅支持同一项目内的 Issue 关联");
        }
        JiraProject project = projectService.requireProject(from.getProjectId());
        if (JiraConstants.PROJECT_ARCHIVED.equals(project.getStatus())) {
            throw new BusinessException("项目已归档，无法建立关联");
        }
        projectService.assertIssueWritable(from.getProjectId());
        // 重复校验：同方向同类型（含逻辑删除行，复活语义）；对称类型反向同类型也拒绝
        JiraIssueLink existing = baseMapper.selectAny(fromIssueId, toIssueId, type);
        if (existing != null && existing.getDelFlag() != null && existing.getDelFlag() == 0) {
            throw new BusinessException("该关联已存在（" + typeLabel(type) + " " + to.getIssueNo() + "）");
        }
        if (SYMMETRIC_TYPES.contains(type)) {
            JiraIssueLink reversed = baseMapper.selectAny(toIssueId, fromIssueId, type);
            if (reversed != null && reversed.getDelFlag() != null && reversed.getDelFlag() == 0) {
                throw new BusinessException("该关联已存在（" + to.getIssueNo() + " 已与 " + from.getIssueNo()
                        + " 建立同类型关联）");
            }
        }
        JiraIssueLink link = new JiraIssueLink();
        link.setFromIssueId(fromIssueId);
        link.setToIssueId(toIssueId);
        link.setLinkType(type);
        if (existing != null) {
            // uk_link 与逻辑删除共存：命中已删除行时复活复用
            baseMapper.resurrect(existing.getLinkId(),
                    StrUtil.blankToDefault(SecurityUtils.getUsername(), "system"));
            link.setLinkId(existing.getLinkId());
        } else {
            save(link);
        }
        // 双方留痕（关联变更历史）
        historyService.recordManualChange(fromIssueId, "关联", null,
                typeLabel(type) + " " + to.getIssueNo(), JiraConstants.SOURCE_LIST);
        historyService.recordManualChange(toIssueId, "关联", null,
                reversedLabel(type) + " " + from.getIssueNo(), JiraConstants.SOURCE_LIST);
        return link;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int deleteLink(Long linkId) {
        if (linkId == null) {
            throw new BusinessException("关联 ID 不能为空");
        }
        JiraIssueLink link = baseMapper.selectById(linkId);
        if (link == null) {
            throw new BusinessException("关联不存在或已被删除");
        }
        JiraIssue from = requireVisibleIssue(link.getFromIssueId());
        JiraIssue to = requireVisibleIssue(link.getToIssueId());
        JiraProject project = projectService.requireProject(from.getProjectId());
        if (JiraConstants.PROJECT_ARCHIVED.equals(project.getStatus())) {
            throw new BusinessException("项目已归档，无法删除关联");
        }
        projectService.assertIssueWritable(from.getProjectId());
        int rows = baseMapper.deleteById(linkId);
        historyService.recordManualChange(link.getFromIssueId(), "关联",
                typeLabel(link.getLinkType()) + " " + to.getIssueNo(), null, JiraConstants.SOURCE_LIST);
        historyService.recordManualChange(link.getToIssueId(), "关联",
                reversedLabel(link.getLinkType()) + " " + from.getIssueNo(), null, JiraConstants.SOURCE_LIST);
        return rows;
    }

    @Override
    public void deleteLinksByIssue(Long issueId) {
        if (issueId == null) {
            return;
        }
        baseMapper.delete(new LambdaQueryWrapper<JiraIssueLink>()
                .eq(JiraIssueLink::getFromIssueId, issueId)
                .or()
                .eq(JiraIssueLink::getToIssueId, issueId));
    }

    // ==================== 私有辅助 ====================

    private static String normalizeType(String raw) {
        String type = raw == null ? "" : raw.trim().toUpperCase(Locale.ROOT);
        if (!LINK_TYPES.contains(type)) {
            throw new BusinessException("关联类型仅支持 BLOCKS/DUPLICATES/RELATES");
        }
        return type;
    }

    /** 发起方视角文案：阻塞 / 重复 / 关联 */
    private static String typeLabel(String linkType) {
        if (JiraConstants.LINK_BLOCKS.equals(linkType)) {
            return "阻塞";
        }
        if (JiraConstants.LINK_DUPLICATES.equals(linkType)) {
            return "重复";
        }
        return "关联";
    }

    /** 目标方视角文案：被阻塞 / 被重复 / 关联（RELATES 双向同文案） */
    private static String reversedLabel(String linkType) {
        if (JiraConstants.LINK_BLOCKS.equals(linkType)) {
            return "被阻塞于";
        }
        if (JiraConstants.LINK_DUPLICATES.equals(linkType)) {
            return "被重复于";
        }
        return "关联";
    }

    /** 按数据权限取 Issue（不可见=不存在） */
    private JiraIssue requireVisibleIssue(Long issueId) {
        JiraIssue q = new JiraIssue();
        q.setIssueId(issueId);
        List<JiraIssue> rows = issueMapper.selectIssueList(q,
                SecurityUtils.isSuperAdmin(), SecurityUtils.getUserId());
        if (rows.isEmpty()) {
            throw new BusinessException("Issue 不存在或无权访问：" + issueId);
        }
        return rows.get(0);
    }
}
