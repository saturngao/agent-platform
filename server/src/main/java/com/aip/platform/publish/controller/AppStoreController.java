package com.aip.platform.publish.controller;

import com.aip.platform.agent.dto.AgentReplyDTO;
import com.aip.platform.agent.service.IAgentService;
import com.aip.platform.common.R;
import com.aip.platform.publish.service.AppStoreService;
import com.aip.platform.workflow.service.IWfDefinitionService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 应用广场端点（10.1-10.3，app-store spec）
 *
 * <p>浏览/搜索/详情/收藏对登录用户开放（无独立权限字符）；
 * 审核操作需要 {@code publish:audit:review}（AuditController）。</p>
 */
@RestController
@RequestMapping("/api/store")
@RequiredArgsConstructor
public class AppStoreController {

    private final AppStoreService storeService;
    private final IWfDefinitionService definitionService;
    private final IAgentService agentService;

    /** 广场应用列表：query {category, keyword, myFavorites} */
    @GetMapping("/apps")
    public R<Map<String, Object>> apps(@RequestParam(value = "category", required = false) String category,
                                       @RequestParam(value = "keyword", required = false) String keyword,
                                       @RequestParam(value = "myFavorites", required = false) Boolean myFavorites) {
        return R.ok(storeService.listApps(category, keyword, myFavorites));
    }

    /** 应用详情：/api/store/apps/{type}/{id} */
    @GetMapping("/apps/{bizType}/{bizId}")
    public R<Map<String, Object>> detail(@PathVariable("bizType") String bizType,
                                         @PathVariable("bizId") Long bizId) {
        return R.ok(storeService.appDetail(bizType, bizId));
    }

    /** 收藏 / 取消收藏：POST /api/store/apps/{type}/{id}/favorite?on=true|false */
    @PostMapping("/apps/{bizType}/{bizId}/favorite")
    public R<Void> favorite(@PathVariable("bizType") String bizType,
                            @PathVariable("bizId") Long bizId,
                            @RequestParam(value = "on", defaultValue = "true") boolean on) {
        if (on) {
            storeService.favorite(bizType, bizId);
        } else {
            storeService.unfavorite(bizType, bizId);
        }
        return R.ok();
    }

    /** 从广场使用工作流：body = 入参，运行后记录使用（Run workflow from store 场景） */
    @PostMapping("/apps/WORKFLOW/{bizId}/run")
    public R<Map<String, Object>> runWorkflow(@PathVariable("bizId") Long bizId,
                                              @RequestBody(required = false) Map<String, Object> params) {
        storeService.recordUse("WORKFLOW", bizId);
        Map<String, Object> safeParams = params == null ? Map.of() : params;
        return R.ok(definitionService.execute(bizId, safeParams, false));
    }

    /** 从广场使用智能体：跳对话页前端处理，这里提供入口计数（Open agent chat 场景） */
    @PostMapping("/apps/AGENT/{bizId}/use")
    public R<Void> useAgent(@PathVariable("bizId") Long bizId) {
        storeService.recordUse("AGENT", bizId);
        return R.ok();
    }
}
