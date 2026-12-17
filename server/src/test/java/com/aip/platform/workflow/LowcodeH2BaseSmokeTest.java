package com.aip.platform.workflow;

import com.aip.platform.agent.entity.AgentConversation;
import com.aip.platform.agent.entity.AgentDefinition;
import com.aip.platform.agent.entity.AgentDefinitionVersion;
import com.aip.platform.agent.entity.AgentMessage;
import com.aip.platform.agent.mapper.AgentConversationMapper;
import com.aip.platform.agent.mapper.AgentDefinitionMapper;
import com.aip.platform.agent.mapper.AgentDefinitionVersionMapper;
import com.aip.platform.agent.mapper.AgentMessageMapper;
import com.aip.platform.llm.entity.LlmModel;
import com.aip.platform.llm.mapper.LlmModelMapper;
import com.aip.platform.publish.entity.ApiCallLog;
import com.aip.platform.publish.entity.ApiKey;
import com.aip.platform.publish.entity.AppFavorite;
import com.aip.platform.publish.mapper.ApiCallLogMapper;
import com.aip.platform.publish.mapper.ApiKeyMapper;
import com.aip.platform.publish.mapper.AppFavoriteMapper;
import com.aip.platform.tools.entity.ToolDefinition;
import com.aip.platform.tools.mapper.ToolDefinitionMapper;
import com.aip.platform.workflow.entity.WfDefinition;
import com.aip.platform.workflow.entity.WfDefinitionVersion;
import com.aip.platform.workflow.entity.WfInstance;
import com.aip.platform.workflow.entity.WfNodeRun;
import com.aip.platform.workflow.entity.WfQuestion;
import com.aip.platform.workflow.mapper.WfDefinitionMapper;
import com.aip.platform.workflow.mapper.WfDefinitionVersionMapper;
import com.aip.platform.workflow.mapper.WfInstanceMapper;
import com.aip.platform.workflow.mapper.WfNodeRunMapper;
import com.aip.platform.workflow.mapper.WfQuestionMapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * 任务 1.4 验收：LowcodeH2Base 建表脚本可启动，
 * 新增 7 实体 + 7 Mapper 与修改后的既有实体全部可在 H2 上正常读写。
 */
class LowcodeH2BaseSmokeTest extends LowcodeH2Base {

    @Test
    void workflowTablesRoundTrip() {
        WfDefinitionMapper defMapper = session.getMapper(WfDefinitionMapper.class);
        WfDefinition def = new WfDefinition();
        def.setDefCode("WF_SMOKE");
        def.setDefName("冒烟流程");
        def.setVersion(0);
        def.setStatus(0);
        def.setPublished(0);
        def.setPublishedVersion(null);
        def.setStoreListed(1);
        def.setDeptId(1L);
        defMapper.insert(def);
        assertNotNull(def.getDefId());
        WfDefinition loaded = defMapper.selectById(def.getDefId());
        assertEquals("WF_SMOKE", loaded.getDefCode());
        assertEquals(1, loaded.getStoreListed());
        assertNull(loaded.getPublishedVersion());

        WfDefinitionVersionMapper verMapper = session.getMapper(WfDefinitionVersionMapper.class);
        WfDefinitionVersion ver = new WfDefinitionVersion();
        ver.setDefId(def.getDefId());
        ver.setVersion(1);
        ver.setGraphJson("{\"nodes\":[],\"edges\":[]}");
        ver.setInputSchema("[]");
        ver.setSkillIdsJson("[]");
        ver.setPublishBy("admin");
        verMapper.insert(ver);
        WfDefinitionVersion verLoaded = verMapper.selectById(ver.getVersionId());
        assertEquals(1, verLoaded.getVersion());
        assertEquals("admin", verLoaded.getPublishBy());

        WfInstanceMapper instMapper = session.getMapper(WfInstanceMapper.class);
        WfInstance inst = new WfInstance();
        inst.setDefId(def.getDefId());
        inst.setDefCode("WF_SMOKE");
        inst.setDefVersion(1);
        inst.setParentRunId(null);
        inst.setStatus(WfInstance.STATUS_RUNNING);
        inst.setCancelFlag(0);
        inst.setTriggerType(WfInstance.TRIGGER_API);
        instMapper.insert(inst);
        WfInstance instLoaded = instMapper.selectById(inst.getInstanceId());
        assertEquals(1, instLoaded.getDefVersion());
        assertEquals(0, instLoaded.getCancelFlag());

        WfNodeRunMapper runMapper = session.getMapper(WfNodeRunMapper.class);
        WfNodeRun run = new WfNodeRun();
        run.setInstanceId(inst.getInstanceId());
        run.setNodeId("code_1");
        run.setNodeType("code");
        run.setStatus(WfNodeRun.STATUS_SKIPPED);
        run.setErrorPolicy("skip");
        run.setRetryCount(0);
        run.setIteration(2);
        run.setSeqNo(3);
        runMapper.insert(run);
        WfNodeRun runLoaded = runMapper.selectById(run.getRunId());
        assertEquals("skip", runLoaded.getErrorPolicy());
        assertEquals(2, runLoaded.getIteration());
        assertEquals(3, runLoaded.getSeqNo());

        WfQuestionMapper qMapper = session.getMapper(WfQuestionMapper.class);
        WfQuestion q = new WfQuestion();
        q.setInstanceId(inst.getInstanceId());
        q.setNodeId("question_1");
        q.setQuestion("确认继续吗？");
        q.setStatus(WfQuestion.STATUS_PENDING);
        qMapper.insert(q);
        assertEquals(1, qMapper.selectByInstanceId(inst.getInstanceId()).size());
        assertEquals(q.getQuestionId(), qMapper.selectLatestPending(inst.getInstanceId()).getQuestionId());
    }

    @Test
    void agentTablesRoundTrip() {
        AgentDefinitionMapper agentMapper = session.getMapper(AgentDefinitionMapper.class);
        AgentDefinition agent = new AgentDefinition();
        agent.setAgentCode("AG_SMOKE");
        agent.setAgentName("冒烟智能体");
        agent.setStatus(AgentDefinition.STATUS_PUBLISHED);
        agent.setMode(AgentDefinition.MODE_WORKFLOW);
        agent.setWorkflowId(5L);
        agent.setPublishedVersion(1);
        agent.setStoreListed(0);
        agent.setAuditStatus(AgentDefinition.AUDIT_APPROVED);
        agent.setUseCount(0);
        agent.setDeptId(1L);
        agentMapper.insert(agent);
        AgentDefinition agentLoaded = agentMapper.selectById(agent.getAgentId());
        assertEquals("workflow", agentLoaded.getMode());
        assertEquals(5L, agentLoaded.getWorkflowId());
        assertEquals(1, agentLoaded.getPublishedVersion());

        AgentDefinitionVersionMapper avMapper = session.getMapper(AgentDefinitionVersionMapper.class);
        AgentDefinitionVersion av = new AgentDefinitionVersion();
        av.setAgentId(agent.getAgentId());
        av.setVersion(1);
        av.setConfigJson("{\"model\":1}");
        av.setPublishBy("admin");
        avMapper.insert(av);
        assertEquals("{\"model\":1}", avMapper.selectById(av.getVersionId()).getConfigJson());

        AgentConversationMapper convMapper = session.getMapper(AgentConversationMapper.class);
        AgentConversation conv = new AgentConversation();
        conv.setAgentId(agent.getAgentId());
        conv.setUserId(1L);
        conv.setVariablesJson("{\"inputs\":{\"q\":\"hi\"}}");
        conv.setMode(AgentConversation.MODE_CHAT);
        conv.setMessageCount(0);
        conv.setStatus(AgentConversation.STATUS_NORMAL);
        convMapper.insert(conv);
        AgentConversation convLoaded = convMapper.selectById(conv.getConvId());
        assertEquals("chat", convLoaded.getMode());
        assertNotNull(convLoaded.getVariablesJson());

        AgentMessageMapper msgMapper = session.getMapper(AgentMessageMapper.class);
        AgentMessage msg = new AgentMessage();
        msg.setConvId(conv.getConvId());
        msg.setRole(AgentMessage.ROLE_ASSISTANT);
        msg.setContent("回复");
        msg.setToolCallsJson("[{\"id\":\"c1\",\"name\":\"t\"}]");
        msg.setToolResultsJson("[{\"id\":\"c1\",\"output\":\"ok\"}]");
        msg.setStatus(AgentMessage.STATUS_NORMAL);
        msgMapper.insert(msg);
        AgentMessage msgLoaded = msgMapper.selectById(msg.getMsgId());
        assertNotNull(msgLoaded.getToolCallsJson());
        assertNotNull(msgLoaded.getToolResultsJson());
    }

    @Test
    void toolAndPublishTablesRoundTrip() {
        ToolDefinitionMapper toolMapper = session.getMapper(ToolDefinitionMapper.class);
        ToolDefinition tool = new ToolDefinition();
        tool.setToolCode("smoke_tool");
        tool.setToolName("冒烟工具");
        tool.setToolType(ToolDefinition.TYPE_BUILTIN);
        tool.setInputSchema("{\"type\":\"object\",\"properties\":{}}");
        tool.setRefId(null);
        tool.setStatus(ToolDefinition.STATUS_ENABLED);
        toolMapper.insert(tool);
        ToolDefinition toolLoaded = toolMapper.selectById(tool.getToolId());
        assertEquals("BUILTIN", toolLoaded.getToolType());
        // @TableLogic 过滤：直接查应可见
        assertEquals("smoke_tool", toolLoaded.getToolCode());

        ApiKeyMapper keyMapper = session.getMapper(ApiKeyMapper.class);
        ApiKey key = new ApiKey();
        key.setKeyHash("deadbeef".repeat(8));
        key.setKeyPrefix("pat_a1b2");
        key.setBizType(ApiKey.BIZ_WORKFLOW);
        key.setBizId(1L);
        key.setName("冒烟密钥");
        key.setRateLimitPm(0);
        key.setStatus(ApiKey.STATUS_ACTIVE);
        key.setCreateBy("admin");
        keyMapper.insert(key);
        ApiKey keyLoaded = keyMapper.selectById(key.getKeyId());
        assertEquals("pat_a1b2", keyLoaded.getKeyPrefix());
        assertEquals("WORKFLOW", keyLoaded.getBizType());

        ApiCallLogMapper logMapper = session.getMapper(ApiCallLogMapper.class);
        ApiCallLog log = new ApiCallLog();
        log.setKeyId(key.getKeyId());
        log.setBizType(ApiKey.BIZ_WORKFLOW);
        log.setBizId(1L);
        log.setStatusCode(200);
        log.setCostMs(12);
        logMapper.insert(log);
        assertEquals(200, logMapper.selectById(log.getLogId()).getStatusCode());

        AppFavoriteMapper favMapper = session.getMapper(AppFavoriteMapper.class);
        AppFavorite fav = new AppFavorite();
        fav.setBizType(AppFavorite.BIZ_AGENT);
        fav.setBizId(1L);
        fav.setUserId(2L);
        favMapper.insert(fav);
        assertEquals(1, count("SELECT COUNT(1) FROM app_favorite"));

        LlmModelMapper modelMapper = session.getMapper(LlmModelMapper.class);
        LlmModel model = new LlmModel();
        model.setModelCode("smoke_model");
        model.setModelName("冒烟模型");
        model.setModelType("chat");
        model.setEndpoint("http://localhost/v1/chat/completions");
        model.setModelNameId("smoke");
        model.setSupportStream(1);
        model.setSupportJson(0);
        model.setSupportTool(1);
        model.setSupportVision(1);
        model.setStatus(0);
        modelMapper.insert(model);
        LlmModel modelLoaded = modelMapper.selectById(model.getModelId());
        assertEquals(1, modelLoaded.getSupportTool());
        assertEquals(1, modelLoaded.getSupportVision());
    }
}
