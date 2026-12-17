package com.aip.platform.publish.controller;

import com.aip.platform.agent.service.IAgentService;
import com.aip.platform.common.BusinessException;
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
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 发布审核端点（10.4，app-store spec Optional publish audit）
 *
 * <p>审核开关 {@code platform.publish.audit-enabled} 开启后，发布变为「提交审核」；
 * approve 触发真正的快照生成（委托 publish 服务），reject 回草稿并记录原因。</p>
 */
@RestController
@RequestMapping("/api/publish/audit")
@RequiredArgsConstructor
public class PublishAuditController {

    private final AppStoreService storeService;
    private final IWfDefinitionService definitionService;
    private final IAgentService agentService;

    /** 待审核列表 */
    @PreAuthorize("@permissionChecker.has('publish:audit:list')")
    @GetMapping("/pending")
    public R<List<Map<String, Object>>> pending() {
        return R.ok(storeService.listPendingAudits());
    }

    /** 审核状态查询（创建人在对象上查看驳回原因） */
    @PreAuthorize("@permissionChecker.has('publish:audit:list')")
    @GetMapping("/{bizType}/{bizId}/status")
    public R<Map<String, Object>> status(@PathVariable("bizType") String bizType,
                                         @PathVariable("bizId") Long bizId) {
        return R.ok(storeService.auditStatusOf(bizType, bizId));
    }

    /** 审核通过：生成发布快照，对象变为已发布（Approve 场景） */
    @PreAuthorize("@permissionChecker.has('publish:audit:review')")
    @PostMapping("/{bizType}/{bizId}/approve")
    public R<Void> approve(@PathVariable("bizType") String bizType,
                           @PathVariable("bizId") Long bizId) {
        storeService.applyAuditDecision(bizType, bizId, true, null);
        if ("WORKFLOW".equals(bizType)) {
            definitionService.publish(bizId, "审核通过发布");
        } else {
            agentService.publish(bizId, "审核通过发布");
        }
        return R.ok();
    }

    /** 审核驳回：回草稿并记录原因（Reject 场景） */
    @PreAuthorize("@permissionChecker.has('publish:audit:review')")
    @PostMapping("/{bizType}/{bizId}/reject")
    public R<Void> reject(@PathVariable("bizType") String bizType,
                          @PathVariable("bizId") Long bizId,
                          @RequestBody(required = false) Map<String, Object> body) {
        String reason = body == null || body.get("reason") == null
                ? "不符合上架要求" : String.valueOf(body.get("reason"));
        if (reason.length() > 500) {
            throw new BusinessException("驳回原因过长（上限 500 字符）");
        }
        storeService.applyAuditDecision(bizType, bizId, false, reason);
        return R.ok();
    }
}
