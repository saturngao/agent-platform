package com.aip.platform.tools.core;

import cn.hutool.core.util.StrUtil;
import com.aip.platform.common.BusinessException;
import com.aip.platform.tools.entity.ToolDefinition;
import com.aip.platform.workflow.engine.WorkflowEngine;
import com.aip.platform.workflow.entity.WfDefinition;
import com.aip.platform.workflow.entity.WfInstance;
import com.aip.platform.workflow.snapshot.SnapshotResolver;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * 工作流工具 provider（6.3，registry spec: Workflow tools）
 *
 * <p>{@code refId}=工作流 defId。注册/解析时校验目标已发布（未发布 → 拒绝）；
 * 入参 Schema 直接取工作流的 input_schema。执行时以 {@code TRIGGER_AGENT_TOOL}
 * 触发引擎跑最新发布快照，返回实例 output_data。</p>
 *
 * <p>来源下线 → resolveWorkflow 抛「已下线」→ 工具不可调用（spec 场景）。
 * WorkflowEngine 经 {@link ObjectProvider} 延迟解析（构造器环防护，同 SubflowExecutor）。</p>
 */
@Slf4j
@Component
public class WorkflowToolProvider implements ToolProvider {

    private final SnapshotResolver snapshotResolver;
    private final ObjectProvider<WorkflowEngine> engineProvider;
    private final ObjectMapper objectMapper;

    public WorkflowToolProvider(SnapshotResolver snapshotResolver,
                                ObjectProvider<WorkflowEngine> engineProvider,
                                ObjectMapper objectMapper) {
        this.snapshotResolver = snapshotResolver;
        this.engineProvider = engineProvider;
        this.objectMapper = objectMapper;
    }

    @Override
    public String toolType() {
        return ToolDefinition.TYPE_WORKFLOW;
    }

    @Override
    public ToolHandle resolve(ToolDefinition tool) {
        Long defId = tool.getRefId();
        if (defId == null) {
            throw new BusinessException("工作流工具[" + tool.getToolName() + "]缺少来源工作流（refId）");
        }
        // 校验来源可用（未发布/已下线 → BusinessException）
        WfDefinition snapshot = snapshotResolver.resolveWorkflow(defId, false);
        String inputSchema = StrUtil.isBlank(snapshot.getInputSchema())
                ? "{\"type\":\"object\",\"properties\":{}}" : snapshot.getInputSchema();
        return new WorkflowToolHandle(tool, snapshot.getDefName(), inputSchema,
                snapshotResolver, engineProvider, objectMapper);
    }

    /** 工作流工具执行（快照解析 + 引擎 AGENT_TOOL 触发） */
    static class WorkflowToolHandle implements ToolHandle {

        private final ToolDefinition tool;
        private final String workflowName;
        private final String inputSchema;
        private final SnapshotResolver snapshotResolver;
        private final ObjectProvider<WorkflowEngine> engineProvider;
        private final ObjectMapper objectMapper;

        WorkflowToolHandle(ToolDefinition tool, String workflowName, String inputSchema,
                           SnapshotResolver snapshotResolver,
                           ObjectProvider<WorkflowEngine> engineProvider,
                           ObjectMapper objectMapper) {
            this.tool = tool;
            this.workflowName = workflowName;
            this.inputSchema = inputSchema;
            this.snapshotResolver = snapshotResolver;
            this.engineProvider = engineProvider;
            this.objectMapper = objectMapper;
        }

        @Override
        public String name() {
            return ToolNameSanitizer.sanitize(tool.getToolCode() == null
                    ? String.valueOf(tool.getRefId()) : tool.getToolCode());
        }

        @Override
        public String description() {
            return StrUtil.isBlank(tool.getDescription())
                    ? "运行工作流「" + workflowName + "」并返回其输出" : tool.getDescription();
        }

        @Override
        public String jsonSchema() {
            return inputSchema;
        }

        @Override
        public String originalRef() {
            return "workflow:" + tool.getRefId();
        }

        @Override
        public String execute(String argsJson) {
            Map<String, Object> params;
            try {
                @SuppressWarnings("unchecked")
                Map<String, Object> parsed = objectMapper.readValue(
                        argsJson == null || argsJson.isBlank() ? "{}" : argsJson, Map.class);
                params = parsed;
            } catch (Exception e) {
                throw new BusinessException("工作流工具入参解析失败：" + e.getMessage());
            }
            // 每次执行解析最新快照（下线即时生效）
            WfDefinition snapshot = snapshotResolver.resolveWorkflow(tool.getRefId(), false);
            WfInstance instance = engineProvider.getObject()
                    .run(snapshot, params, WfInstance.TRIGGER_AGENT_TOOL);
            if (!WfInstance.STATUS_SUCCESS.equals(instance.getStatus())) {
                String reason = StrUtil.nullToEmpty(instance.getErrorMsg());
                if (WfInstance.STATUS_WAITING.equals(instance.getStatus())) {
                    reason = "工作流包含人工介入节点，暂不支持作为工具调用";
                }
                throw new BusinessException("工作流工具[" + tool.getToolName() + "]执行失败：" + reason);
            }
            String output = instance.getOutputData();
            return StrUtil.isBlank(output) ? "{}" : output;
        }
    }
}
