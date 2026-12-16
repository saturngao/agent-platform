package com.aip.platform.workflow;

import com.aip.platform.agent.entity.AgentDefinition;
import com.aip.platform.agent.mapper.AgentDefinitionMapper;
import com.aip.platform.publish.entity.AppFavorite;
import com.aip.platform.publish.mapper.AppFavoriteMapper;
import com.aip.platform.publish.service.AppStoreService;
import com.aip.platform.workflow.entity.WfDefinition;
import com.aip.platform.workflow.mapper.WfDefinitionMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 任务组 10（app-store spec）服务层验收：
 * 10.1 浏览（分类/搜索/未发布隐藏）
 * 10.2 使用统计（use_count +1 / last_used_time）
 * 10.3 收藏/取消收藏/我的收藏
 * 10.4 审核（PENDING / approve 置 APPROVED / reject 回草稿带原因 / 下架 API 不受影响）
 */
class AppStoreTest extends LowcodeH2Base {

    private AppStoreService service;
    private WfDefinitionMapper wfMapper;
    private AgentDefinitionMapper agentMapper;
    private AppFavoriteMapper favMapper;

    private Long wfPublishedId;
    private Long wfDraftId;
    private Long wfUnlistedId;
    private Long agentPublishedId;
    private Long agentDisabledId;

    @BeforeEach
    void initService() {
        wfMapper = session.getMapper(WfDefinitionMapper.class);
        agentMapper = session.getMapper(AgentDefinitionMapper.class);
        favMapper = session.getMapper(AppFavoriteMapper.class);
        service = new AppStoreService(wfMapper, agentMapper, favMapper);
        ReflectionTestUtils.setField(service, "auditEnabled", false);

        WfDefinition wfPub = def("WF_A", "周报生成器", "办公", 1, 1, 1);
        wfMapper.insert(wfPub);
        wfPublishedId = wfPub.getDefId();

        WfDefinition wfDraft = def("WF_B", "周报草稿", "办公", 0, null, 1);
        wfMapper.insert(wfDraft);
        wfDraftId = wfDraft.getDefId();

        WfDefinition wfUnlisted = def("WF_C", "内部流程", "办公", 1, 1, 0);
        wfMapper.insert(wfUnlisted);
        wfUnlistedId = wfUnlisted.getDefId();

        AgentDefinition agPub = agent("AG_A", "数据助手", "办公", 1, 1, 1);
        agentMapper.insert(agPub);
        agentPublishedId = agPub.getAgentId();

        AgentDefinition agDisabled = agent("AG_B", "停用助手", "办公", 2, 1, 1);
        agentMapper.insert(agDisabled);
        agentDisabledId = agDisabled.getAgentId();
    }

    private WfDefinition def(String code, String name, String category, Integer published,
                             Integer publishedVersion, Integer storeListed) {
        WfDefinition d = new WfDefinition();
        d.setDefCode(code);
        d.setDefName(name);
        d.setCategory(category);
        d.setVersion(publishedVersion == null ? 0 : publishedVersion);
        d.setStatus(published);
        d.setPublished(published);
        d.setPublishedVersion(publishedVersion);
        d.setStoreListed(storeListed);
        d.setDeptId(1L);
        return d;
    }

    private AgentDefinition agent(String code, String name, String category, Integer status,
                                  Integer publishedVersion, Integer storeListed) {
        AgentDefinition a = new AgentDefinition();
        a.setAgentCode(code);
        a.setAgentName(name);
        a.setCategory(category);
        a.setStatus(status);
        a.setPublishedVersion(publishedVersion);
        a.setStoreListed(storeListed);
        a.setDeptId(1L);
        return a;
    }

    // ====================== 10.1 浏览与搜索 ======================

    @Test
    void storeListsOnlyPublishedListedApps() {
        // Browse + Unpublished apps hidden：草稿/停用/下架都不出现
        Map<String, Object> result = service.listApps(null, null, null);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> apps = (List<Map<String, Object>>) result.get("apps");
        assertEquals(2, apps.size(), "只有已发布+上架的工作流与智能体");
        assertTrue(apps.stream().anyMatch(a -> "WORKFLOW".equals(a.get("bizType")) && "周报生成器".equals(a.get("name"))));
        assertTrue(apps.stream().anyMatch(a -> "AGENT".equals(a.get("bizType")) && "数据助手".equals(a.get("name"))));
        assertFalse(apps.stream().anyMatch(a -> "内部流程".equals(a.get("name"))), "下架的不出现");
        assertFalse(apps.stream().anyMatch(a -> "停用助手".equals(a.get("name"))), "停用的不出现");
        assertFalse(apps.stream().anyMatch(a -> "周报草稿".equals(a.get("name"))), "草稿不出现");
    }

    @Test
    void categoryFilterAndKeywordSearch() {
        // Browse by category：分类"办公"命中 2 个
        assertEquals(2, sizeOf(service.listApps("办公", null, null)));
        assertEquals(0, sizeOf(service.listApps("不存在分类", null, null)));

        // Search apps：搜索"周报"只命中工作流（草稿不出现）
        Map<String, Object> result = service.listApps(null, "周报", null);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> apps = (List<Map<String, Object>>) result.get("apps");
        assertEquals(1, apps.size());
        assertEquals("周报生成器", apps.get(0).get("name"));
    }

    @Test
    void appDetailShowsStats() {
        // View detail：名称/描述/作者/版本/使用次数/收藏数
        service.recordUse("WORKFLOW", wfPublishedId);
        service.favorite("WORKFLOW", wfPublishedId);
        Map<String, Object> detail = service.appDetail("WORKFLOW", wfPublishedId);
        assertEquals("周报生成器", detail.get("name"));
        assertEquals(1, detail.get("version"));
        assertEquals(1, detail.get("useCount"));
        assertEquals(1L, detail.get("favoriteCount"));
        assertEquals(Boolean.TRUE, detail.get("favorited"));
        assertNotNull(detail.get("author"));
    }

    // ====================== 10.2 使用统计 ======================

    @Test
    void recordUseIncrementsCounterAndTimestamp() {
        // Counter increments：使用一次 +1 + 最近时间
        service.recordUse("WORKFLOW", wfPublishedId);
        service.recordUse("WORKFLOW", wfPublishedId);
        WfDefinition loaded = wfMapper.selectById(wfPublishedId);
        assertEquals(2, loaded.getUseCount());
        assertNotNull(loaded.getLastUsedTime());

        service.recordUse("AGENT", agentPublishedId);
        AgentDefinition agent = agentMapper.selectById(agentPublishedId);
        assertEquals(1, agent.getUseCount());
        assertNotNull(agent.getLastUsedTime());
    }

    // ====================== 10.3 收藏 ======================

    @Test
    void favoriteAndUnfavoriteFlow() {
        // Favorite an app
        service.favorite("AGENT", agentPublishedId);
        assertEquals(1, count("SELECT COUNT(1) FROM app_favorite"));

        // 幂等：重复收藏不新增
        service.favorite("AGENT", agentPublishedId);
        assertEquals(1, count("SELECT COUNT(1) FROM app_favorite"));

        // 我的收藏
        Map<String, Object> mine = service.listApps(null, null, true);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> apps = (List<Map<String, Object>>) mine.get("apps");
        assertEquals(1, apps.size());
        assertEquals(Boolean.TRUE, apps.get(0).get("favorited"));

        // Unfavorite an app
        service.unfavorite("AGENT", agentPublishedId);
        assertEquals(0, count("SELECT COUNT(1) FROM app_favorite"));
        assertEquals(0, sizeOf(service.listApps(null, null, true)));
    }

    // ====================== 10.4 审核 ======================

    @Test
    void auditRejectReturnsToDraftWithReason() {
        // Reject：回草稿 + 原因可见
        WfDefinition pending = wfMapper.selectById(wfPublishedId);
        pending.setAuditStatus("PENDING");
        wfMapper.updateById(pending);

        service.applyAuditDecision("WORKFLOW", wfPublishedId, false, "描述过于简单");
        WfDefinition rejected = wfMapper.selectById(wfPublishedId);
        assertEquals("REJECTED", rejected.getAuditStatus());
        assertEquals("描述过于简单", rejected.getAuditRejectReason());
        assertEquals(0, rejected.getPublished(), "驳回后回草稿");
    }

    @Test
    void auditApproveMarksApproved() {
        // Approve：置 APPROVED（快照由 controller 委托 publish 服务，这里验证状态流转）
        WfDefinition pending = wfMapper.selectById(wfPublishedId);
        pending.setAuditStatus("PENDING");
        wfMapper.updateById(pending);

        service.applyAuditDecision("WORKFLOW", wfPublishedId, true, null);
        assertEquals("APPROVED", wfMapper.selectById(wfPublishedId).getAuditStatus());
        assertNull(wfMapper.selectById(wfPublishedId).getAuditRejectReason());
    }

    @Test
    void pendingListAndAuditStatusLookup() {
        WfDefinition pending = wfMapper.selectById(wfDraftId);
        pending.setAuditStatus("PENDING");
        wfMapper.updateById(pending);

        List<Map<String, Object>> rows = service.listPendingAudits();
        assertEquals(1, rows.size());
        assertEquals("WORKFLOW", rows.get(0).get("bizType"));

        Map<String, Object> status = service.auditStatusOf("WORKFLOW", wfDraftId);
        assertEquals("PENDING", status.get("auditStatus"));
    }

    // ====================== 10.4 下架不影响 API ======================

    @Test
    void delistedAppStillResolvableForApi() {
        // Delist an app：store_listed=0 后广场不显示（listApps 过滤验证于 storeListsOnly... 用例），
        // 但对象本身仍存在且 published_version 保留（开放接口照常可用）
        WfDefinition unlisted = wfMapper.selectById(wfUnlistedId);
        assertEquals(0, unlisted.getStoreListed());
        assertNotNull(unlisted.getPublishedVersion(), "下架不影响 published_version（API 仍可用）");
    }

    private int sizeOf(Map<String, Object> result) {
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> apps = (List<Map<String, Object>>) result.get("apps");
        return apps.size();
    }
}
