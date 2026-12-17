package com.aip.platform.workflow.engine.executor;

import cn.hutool.core.util.StrUtil;
import com.aip.platform.common.BusinessException;
import com.aip.platform.workflow.dto.GraphNode;
import com.aip.platform.workflow.engine.NodeData;
import com.aip.platform.workflow.engine.NodeExecutor;
import com.aip.platform.workflow.engine.NodeType;
import com.aip.platform.workflow.engine.WorkflowEngine;
import com.aip.platform.workflow.engine.WorkflowContext;
import com.aip.platform.workflow.entity.WfDefinition;
import com.aip.platform.workflow.entity.WfInstance;
import com.aip.platform.workflow.mapper.WfInstanceMapper;
import com.aip.platform.workflow.snapshot.SnapshotResolver;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 子流程节点执行器（4.3，versioning 3.5：按 defId 解析最新发布快照）
 *
 * <p>data 约定：{@code defId}（目标工作流定义ID）、{@code params}（入参 Map，值支持变量渲染）、
 * {@code outputVar}。执行时以 {@code TRIGGER_SUBFLOW} 走引擎（新实例，wf_instance 记
 * def_version 快照版本 + parent_run_id 关联父实例），节点输出目标实例的 output_data。</p>
 *
 * <p>目标未发布/已下线 → 节点失败（node-library spec）。自引用/环校验在保存时做
 * （WfDefinitionServiceImpl，DFS 遍历 subflow 引用链），运行时再兜底自引用。</p>
 *
 * <p>注意：WorkflowEngine 构造会注入全部 NodeExecutor（含本类），形成构造器环，
 * 因此这里用 {@link ObjectProvider} 延迟解析（Spring Boot 3.x 默认禁止循环依赖）。</p>
 */
@Slf4j
@Component
public class SubflowExecutor implements NodeExecutor {

    private final ObjectProvider<WorkflowEngine> engineProvider;
    private final SnapshotResolver snapshotResolver;
    private final WfInstanceMapper instanceMapper;
    private final com.fasterxml.jackson.databind.ObjectMapper objectMapper;

    public SubflowExecutor(ObjectProvider<WorkflowEngine> engineProvider,
                           SnapshotResolver snapshotResolver,
                           WfInstanceMapper instanceMapper,
                           com.fasterxml.jackson.databind.ObjectMapper objectMapper) {
        this.engineProvider = engineProvider;
        this.snapshotResolver = snapshotResolver;
        this.instanceMapper = instanceMapper;
        this.objectMapper = objectMapper;
    }

    @Override
    public String getType() {
        return NodeType.SUBFLOW.getCode();
    }

    @Override
    public void execute(GraphNode node, WorkflowContext context) {
        Map<String, Object> data = NodeData.of(node);
        Long defId = NodeData.toLong(data.get("defId"));
        if (defId == null) {
            throw new BusinessException("子流程节点[" + node.getName() + "]未配置目标工作流（defId）");
        }
        // 自引用防护（保存时已校验，运行时兜底）
        if (context.getInstance() != null && defId.equals(context.getInstance().getDefId())) {
            throw new BusinessException("子流程节点[" + node.getName() + "]不能指向自身工作流");
        }
        // 3.5：解析最新发布快照（未发布/已下线抛业务异常 → 节点失败）
        WfDefinition target = snapshotResolver.resolveWorkflow(defId, false);

        // 入参渲染：params Map 的值支持 {{var}} 占位符
        Map<String, Object> params = renderParams(context, data.get("params"));

        // 以 SUBFLOW 触发走引擎（ObjectProvider 延迟取，绕开构造器环）
        WfInstance sub = engineProvider.getObject().run(target, params, WfInstance.TRIGGER_SUBFLOW);
        linkParentRun(context, sub);

        if (WfInstance.STATUS_FAILED.equals(sub.getStatus())) {
            throw new BusinessException("子流程节点[" + node.getName() + "]执行失败："
                    + StrUtil.nullToEmpty(sub.getErrorMsg()));
        }
        if (WfInstance.STATUS_STOPPED.equals(sub.getStatus())) {
            throw new BusinessException("子流程节点[" + node.getName() + "]已被取消");
        }
        // WAITING（子流程含 question 节点）：同步链路不等待，给出明确指引
        if (WfInstance.STATUS_WAITING.equals(sub.getStatus())) {
            throw new BusinessException("子流程节点[" + node.getName()
                    + "]进入人工介入等待，暂不支持在子流程中同步等待回复，请把 question 节点上移到主流程");
        }
        context.setNodeOutput(node, parseOutput(sub.getOutputData()));
        log.debug("子流程节点[{}]完成，子实例={} 状态={}", node.getName(), sub.getInstanceId(), sub.getStatus());
    }

    /** 入参渲染：Map 值逐项渲染（纯占位符保留原始类型） */
    private Map<String, Object> renderParams(WorkflowContext context, Object rawParams) {
        Map<String, Object> params = new LinkedHashMap<>();
        if (rawParams instanceof Map<?, ?> map) {
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                String key = String.valueOf(entry.getKey());
                Object value = entry.getValue();
                if (value instanceof String text) {
                    params.put(key, resolvePlain(context, text));
                } else {
                    params.put(key, value);
                }
            }
        }
        return params;
    }

    /** 纯占位符（{{x}}）取原始值，否则按模板渲染字符串 */
    private Object resolvePlain(WorkflowContext context, String text) {
        String trimmed = text.trim();
        if (trimmed.startsWith("{{") && trimmed.endsWith("}}") && trimmed.indexOf("}}", 2) == trimmed.length() - 2) {
            return context.getVariable(trimmed.substring(2, trimmed.length() - 2).trim());
        }
        return context.render(text);
    }

    /** 子实例回写 parent_run_id（父实例关联，供运行实例列表追溯） */
    private void linkParentRun(WorkflowContext context, WfInstance sub) {
        try {
            if (context.getInstance() != null && sub.getInstanceId() != null) {
                WfInstance patch = new WfInstance();
                patch.setInstanceId(sub.getInstanceId());
                patch.setParentRunId(context.getInstance().getInstanceId());
                instanceMapper.updateById(patch);
            }
        } catch (Exception e) {
            log.warn("子流程父实例关联失败：{}", e.getMessage());
        }
    }

    /** 输出还原：JSON 字符串解成对象，失败原样返回 */
    private Object parseOutput(String outputData) {
        if (StrUtil.isBlank(outputData)) {
            return null;
        }
        try {
            return objectMapper.readValue(outputData, Object.class);
        } catch (Exception e) {
            return outputData;
        }
    }
}
