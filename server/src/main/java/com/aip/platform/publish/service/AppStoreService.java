package com.aip.platform.publish.service;

import com.aip.platform.agent.entity.AgentDefinition;
import com.aip.platform.agent.mapper.AgentDefinitionMapper;
import com.aip.platform.common.BusinessException;
import com.aip.platform.common.SecurityUtils;
import com.aip.platform.security.LoginUser;
import com.aip.platform.publish.entity.AppFavorite;
import com.aip.platform.publish.mapper.AppFavoriteMapper;
import com.aip.platform.workflow.entity.WfDefinition;
import com.aip.platform.workflow.mapper.WfDefinitionMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 应用广场服务（10.1-10.4，app-store spec）
 *
 * <ul>
 *   <li>浏览：已发布（published_version 非空）+ 上架（store_listed=1）+ 智能体未停用；
 *       分类筛选、关键字搜索（名称/描述）、use_count 排序；</li>
 *   <li>收藏：app_favorite 唯一键 (biz_type, biz_id, user_id)；</li>
 *   <li>使用统计：use_count / last_used_time（工作流与智能体都计数）；</li>
 *   <li>审核（10.4）：platform.publish.audit-enabled 开关；开启后 publish() 变为提交审核
 *       （PENDING，不生成快照），approve 生成快照、reject 回草稿并留原因。</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AppStoreService {

    private final WfDefinitionMapper wfMapper;
    private final AgentDefinitionMapper agentMapper;
    private final AppFavoriteMapper favoriteMapper;

    /** 发布审核开关（10.4，默认关闭） */
    @Value("${platform.publish.audit-enabled:false}")
    private boolean auditEnabled;

    // ====================== 10.1 广场浏览 / 搜索 ======================

    /**
     * 广场应用列表：已发布 + 上架；分类筛选、关键字搜索；usage 降序 + 创建时间降序。
     * includeFavorites=true 时附加「是否已收藏」标记（我的收藏页也走这里）。
     */
    public Map<String, Object> listApps(String category, String keyword, Boolean myFavorites) {
        Long userId = currentUserId();
        List<Long> favoriteIds = myFavorites != null && myFavorites
                ? favoriteIdsOf("ALL", userId) : List.of();

        List<Map<String, Object>> apps = new ArrayList<>();
        // 工作流：published_version 非空 + store_listed=1
        for (WfDefinition def : wfMapper.selectList(new com.baomidou.mybatisplus.core.conditions.query
                .LambdaQueryWrapper<WfDefinition>()
                .isNotNull(WfDefinition::getPublishedVersion)
                .eq(WfDefinition::getStoreListed, 1)
                .eq(category != null && !category.isBlank(), WfDefinition::getCategory, category)
                .and(keyword != null && !keyword.isBlank(), w -> w
                        .like(WfDefinition::getDefName, keyword)
                        .or().like(WfDefinition::getDescription, keyword))
                .orderByDesc(WfDefinition::getUseCount)
                .orderByDesc(WfDefinition::getDefId))) {
            if (inFavorites(favoriteIds, "WORKFLOW", def.getDefId(), myFavorites)) {
                apps.add(toWorkflowApp(def, favoriteIds.contains(favKey("WORKFLOW", def.getDefId()))));
            }
        }
        // 智能体：published_version 非空 + store_listed=1 + status!=2（停用）
        for (AgentDefinition agent : agentMapper.selectList(
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<AgentDefinition>()
                        .isNotNull(AgentDefinition::getPublishedVersion)
                        .eq(AgentDefinition::getStoreListed, 1)
                        .ne(AgentDefinition::getStatus, 2)
                        .eq(category != null && !category.isBlank(), AgentDefinition::getCategory, category)
                        .and(keyword != null && !keyword.isBlank(), w -> w
                                .like(AgentDefinition::getAgentName, keyword)
                                .or().like(AgentDefinition::getPrologue, keyword))
                        .orderByDesc(AgentDefinition::getUseCount)
                        .orderByDesc(AgentDefinition::getAgentId))) {
            if (inFavorites(favoriteIds, "AGENT", agent.getAgentId(), myFavorites)) {
                apps.add(toAgentApp(agent, favoriteIds.contains(favKey("AGENT", agent.getAgentId()))));
            }
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("apps", apps);
        result.put("total", apps.size());
        result.put("auditEnabled", auditEnabled);
        return result;
    }

    /** 应用详情（App detail page：名称/图标/描述/作者/版本/使用次数/收藏数） */
    public Map<String, Object> appDetail(String bizType, Long bizId) {
        Long favCount = favoriteMapper.selectCount(new com.baomidou.mybatisplus.core.conditions.query
                .LambdaQueryWrapper<AppFavorite>()
                .eq(AppFavorite::getBizType, bizType)
                .eq(AppFavorite::getBizId, bizId));
        Map<String, Object> app;
        if (AppFavorite.BIZ_WORKFLOW.equals(bizType) || "WORKFLOW".equals(bizType)) {
            WfDefinition def = wfMapper.selectById(bizId);
            if (def == null) {
                throw new BusinessException("应用不存在");
            }
            app = toWorkflowApp(def, false);
        } else {
            AgentDefinition agent = agentMapper.selectById(bizId);
            if (agent == null) {
                throw new BusinessException("应用不存在");
            }
            app = toAgentApp(agent, false);
        }
        app.put("favoriteCount", favCount);
        app.put("favorited", isFavorited(bizType, bizId, currentUserId()));
        return app;
    }

    // ====================== 10.2 使用统计 ======================

    /** 使用一次：use_count +1、last_used_time 更新（Counter increments 场景） */
    public void recordUse(String bizType, Long bizId) {
        LocalDateTime now = LocalDateTime.now();
        if ("WORKFLOW".equals(bizType)) {
            WfDefinition def = wfMapper.selectById(bizId);
            if (def == null) {
                return;
            }
            WfDefinition patch = new WfDefinition();
            patch.setDefId(bizId);
            patch.setUseCount((def.getUseCount() == null ? 0 : def.getUseCount()) + 1);
            patch.setLastUsedTime(now);
            wfMapper.updateById(patch);
        } else {
            AgentDefinition agent = agentMapper.selectById(bizId);
            if (agent == null) {
                return;
            }
            AgentDefinition patch = new AgentDefinition();
            patch.setAgentId(bizId);
            patch.setUseCount((agent.getUseCount() == null ? 0 : agent.getUseCount()) + 1);
            patch.setLastUsedTime(now);
            agentMapper.updateById(patch);
        }
    }

    // ====================== 10.3 收藏 ======================

    /** 收藏（幂等：唯一键冲突时忽略） */
    public void favorite(String bizType, Long bizId) {
        Long userId = currentUserId();
        requireAppExists(bizType, bizId);
        Long exists = favoriteMapper.selectCount(new com.baomidou.mybatisplus.core.conditions.query
                .LambdaQueryWrapper<AppFavorite>()
                .eq(AppFavorite::getBizType, bizType)
                .eq(AppFavorite::getBizId, bizId)
                .eq(AppFavorite::getUserId, userId));
        if (exists != null && exists > 0) {
            return;
        }
        AppFavorite fav = new AppFavorite();
        fav.setBizType(bizType);
        fav.setBizId(bizId);
        fav.setUserId(userId);
        try {
            favoriteMapper.insert(fav);
        } catch (Exception e) {
            // 并发下唯一键冲突：幂等处理
            log.debug("收藏唯一键冲突（幂等忽略）: {}", e.getMessage());
        }
    }

    /** 取消收藏 */
    public void unfavorite(String bizType, Long bizId) {
        favoriteMapper.delete(new com.baomidou.mybatisplus.core.conditions.query
                .LambdaQueryWrapper<AppFavorite>()
                .eq(AppFavorite::getBizType, bizType)
                .eq(AppFavorite::getBizId, bizId)
                .eq(AppFavorite::getUserId, currentUserId()));
    }

    private boolean isFavorited(String bizType, Long bizId, Long userId) {
        if (userId == null) {
            return false;
        }
        Long count = favoriteMapper.selectCount(new com.baomidou.mybatisplus.core.conditions.query
                .LambdaQueryWrapper<AppFavorite>()
                .eq(AppFavorite::getBizType, bizType)
                .eq(AppFavorite::getBizId, bizId)
                .eq(AppFavorite::getUserId, userId));
        return count != null && count > 0;
    }

    private List<Long> favoriteIdsOf(String scope, Long userId) {
        if (userId == null) {
            return List.of();
        }
        // 压缩编码：type*1e10 + id，便于统一 contains 判断
        List<Long> keys = new ArrayList<>();
        for (AppFavorite fav : favoriteMapper.selectList(
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<AppFavorite>()
                        .eq(AppFavorite::getUserId, userId))) {
            keys.add(favKey(fav.getBizType(), fav.getBizId()));
        }
        return keys;
    }

    private long favKey(String bizType, Long bizId) {
        return ("AGENT".equals(bizType) ? 1_000_000_000_00L : 0L) + (bizId == null ? 0 : bizId);
    }

    private boolean inFavorites(List<Long> favoriteKeys, String bizType, Long bizId, Boolean myFavorites) {
        if (myFavorites == null || !myFavorites) {
            return true;
        }
        return favoriteKeys.contains(favKey(bizType, bizId));
    }

    // ====================== 10.4 发布审核 ======================

    /** 审核开关状态（前端提交按钮文案用） */
    public boolean auditEnabled() {
        return auditEnabled;
    }

    /** 待审核列表（工作流 + 智能体的 PENDING 记录；含最近一次驳回原因供创建人查看） */
    public List<Map<String, Object>> listPendingAudits() {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (WfDefinition def : wfMapper.selectList(new com.baomidou.mybatisplus.core.conditions.query
                .LambdaQueryWrapper<WfDefinition>()
                .eq(WfDefinition::getAuditStatus, "PENDING")
                .orderByDesc(WfDefinition::getDefId))) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("bizType", "WORKFLOW");
            row.put("bizId", def.getDefId());
            row.put("name", def.getDefName());
            row.put("code", def.getDefCode());
            row.put("category", def.getCategory());
            row.put("submitBy", def.getUpdateBy() != null ? def.getUpdateBy() : def.getCreateBy());
            row.put("submitTime", def.getUpdateTime() != null ? def.getUpdateTime() : def.getCreateTime());
            rows.add(row);
        }
        for (AgentDefinition agent : agentMapper.selectList(
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<AgentDefinition>()
                        .eq(AgentDefinition::getAuditStatus, "PENDING")
                        .orderByDesc(AgentDefinition::getAgentId))) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("bizType", "AGENT");
            row.put("bizId", agent.getAgentId());
            row.put("name", agent.getAgentName());
            row.put("code", agent.getAgentCode());
            row.put("category", agent.getCategory());
            row.put("submitBy", agent.getUpdateBy() != null ? agent.getUpdateBy() : agent.getCreateBy());
            row.put("submitTime", agent.getUpdateTime() != null ? agent.getUpdateTime() : agent.getCreateTime());
            rows.add(row);
        }
        return rows;
    }

    /** 审核历史（含驳回原因，供创建人在自己对象上查看） */
    public Map<String, Object> auditStatusOf(String bizType, Long bizId) {
        Map<String, Object> result = new HashMap<>();
        if ("WORKFLOW".equals(bizType)) {
            WfDefinition def = wfMapper.selectById(bizId);
            if (def != null) {
                result.put("auditStatus", def.getAuditStatus());
                result.put("rejectReason", def.getAuditRejectReason());
            }
        } else {
            AgentDefinition agent = agentMapper.selectById(bizId);
            if (agent != null) {
                result.put("auditStatus", agent.getAuditStatus());
                result.put("rejectReason", agent.getAuditRejectReason());
            }
        }
        return result;
    }

    /**
     * 审核通过（Approve 场景）：由发布服务生成快照并置为已发布。
     * 这里只改状态；快照生成回调通过 auditHandler 注入（避免循环依赖，controller 层组装）。
     */
    public void applyAuditDecision(String bizType, Long bizId, boolean approve, String rejectReason) {
        if (approve) {
            // 快照生成由 controller 调用 publish 服务完成，这里置审核状态
            updateAuditStatus(bizType, bizId, "APPROVED", null);
        } else {
            // Reject：回草稿（published=0），创建人可见驳回原因（存 remark）
            updateAuditStatus(bizType, bizId, "REJECTED", rejectReason);
            if ("WORKFLOW".equals(bizType)) {
                WfDefinition patch = new WfDefinition();
                patch.setDefId(bizId);
                patch.setPublished(0);
                wfMapper.updateById(patch);
            } else {
                AgentDefinition patch = new AgentDefinition();
                patch.setAgentId(bizId);
                patch.setStatus(0);
                agentMapper.updateById(patch);
            }
        }
    }

    private void updateAuditStatus(String bizType, Long bizId, String status, String rejectReason) {
        if ("WORKFLOW".equals(bizType)) {
            WfDefinition patch = new WfDefinition();
            patch.setDefId(bizId);
            patch.setAuditStatus(status);
            if (rejectReason != null) {
                patch.setAuditRejectReason(rejectReason);
            }
            wfMapper.updateById(patch);
        } else {
            AgentDefinition patch = new AgentDefinition();
            patch.setAgentId(bizId);
            patch.setAuditStatus(status);
            if (rejectReason != null) {
                patch.setAuditRejectReason(rejectReason);
            }
            agentMapper.updateById(patch);
        }
    }

    // ====================== 工具 ======================

    private void requireAppExists(String bizType, Long bizId) {
        if ("WORKFLOW".equals(bizType)) {
            if (wfMapper.selectById(bizId) == null) {
                throw new BusinessException("应用不存在");
            }
        } else {
            if (agentMapper.selectById(bizId) == null) {
                throw new BusinessException("应用不存在");
            }
        }
    }

    private Map<String, Object> toWorkflowApp(WfDefinition def, boolean favorited) {
        Map<String, Object> app = new LinkedHashMap<>();
        app.put("bizType", "WORKFLOW");
        app.put("bizId", def.getDefId());
        app.put("code", def.getDefCode());
        app.put("name", def.getDefName());
        app.put("category", def.getCategory());
        app.put("icon", def.getIcon());
        app.put("description", def.getDescription());
        app.put("author", def.getCreateBy());
        app.put("version", def.getPublishedVersion());
        app.put("useCount", def.getUseCount() == null ? 0 : def.getUseCount());
        app.put("lastUsedTime", def.getLastUsedTime());
        app.put("inputSchema", def.getInputSchema());
        app.put("favorited", favorited);
        return app;
    }

    private Map<String, Object> toAgentApp(AgentDefinition agent, boolean favorited) {
        Map<String, Object> app = new LinkedHashMap<>();
        app.put("bizType", "AGENT");
        app.put("bizId", agent.getAgentId());
        app.put("code", agent.getAgentCode());
        app.put("name", agent.getAgentName());
        app.put("category", agent.getCategory());
        app.put("icon", agent.getAvatar());
        app.put("description", agent.getPrologue());
        app.put("author", agent.getCreateBy());
        app.put("version", agent.getPublishedVersion());
        app.put("useCount", agent.getUseCount() == null ? 0 : agent.getUseCount());
        app.put("lastUsedTime", agent.getLastUsedTime());
        app.put("modelName", agent.getModelName());
        app.put("favorited", favorited);
        return app;
    }

    private Long currentUserId() {
        LoginUser user = SecurityUtils.getLoginUser();
        return user == null ? null : user.getUserId();
    }
}
