package com.aip.platform.agent.service.impl;

import cn.hutool.core.util.IdUtil;
import cn.hutool.core.util.StrUtil;
import com.aip.platform.agent.dto.AgentReplyDTO;
import com.aip.platform.agent.entity.AgentConversation;
import com.aip.platform.agent.entity.AgentDefinition;
import com.aip.platform.agent.entity.AgentMessage;
import com.aip.platform.agent.mapper.AgentConversationMapper;
import com.aip.platform.agent.mapper.AgentDefinitionMapper;
import com.aip.platform.agent.mapper.AgentMessageMapper;
import com.aip.platform.agent.runtime.AgentSnapshot;
import com.aip.platform.agent.runtime.AgentStreamEvents;
import com.aip.platform.agent.runtime.ChatModeRunner;
import com.aip.platform.agent.runtime.ConversationState;
import com.aip.platform.agent.runtime.StreamEventListener;
import com.aip.platform.agent.runtime.WorkflowModeRunner;
import com.aip.platform.agent.service.IAgentService;
import com.aip.platform.common.BusinessException;
import com.aip.platform.common.PageQuery;
import com.aip.platform.common.PageResult;
import com.aip.platform.common.SecurityUtils;
import com.aip.platform.llm.client.LlmClient;
import com.aip.platform.llm.entity.LlmModel;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Flux;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 智能体模块服务实现
 *
 * <p>说明：chat / chatStream 刻意不加 @Transactional —— 调用大模型失败时也要保证
 * 用户消息与失败记录已经落库（刷新页面可见），因此这两条链路的每一次写库都是独立提交。</p>
 *
 * <p>D6 瘦身（7.6）：消息组装、工具循环、知识/技能注入、消息持久化全部下沉到
 * {@link ChatModeRunner} / {@link WorkflowModeRunner}，本类只保留 CRUD 与编排入口。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AgentServiceImpl implements IAgentService {

    /** 自动建会话时标题的最大长度 */
    private static final int TITLE_MAX_LEN = 20;

    private final AgentDefinitionMapper agentMapper;
    private final AgentConversationMapper conversationMapper;
    private final AgentMessageMapper messageMapper;
    private final LlmClient llmClient;
    private final ObjectMapper objectMapper;
    /** 技能服务：用于把挂载的技能内容注入系统提示词（快照/绑定回显） */
    private final com.aip.platform.skill.service.ISkillService skillService;

    /** chat 模式 Runner（7.4） */
    private final ChatModeRunner chatModeRunner;

    /** 发布审核开关（app-store spec 10.4：开启后 publish 变为提交审核） */
    @Value("${platform.publish.audit-enabled:false}")
    private boolean auditEnabled;

    /** workflow 模式 Runner（7.5） */
    private final WorkflowModeRunner workflowModeRunner;

    /** 知识库服务：回显智能体绑定的知识库名称 */
    private final com.aip.platform.knowledge.service.IKnowledgeBaseService knowledgeBaseService;

    /** 智能体版本快照 Mapper */
    private final com.aip.platform.agent.mapper.AgentDefinitionVersionMapper agentVersionMapper;

    /** 快照解析器：对话入口统一从这里取智能体配置（versioning spec） */
    private final com.aip.platform.workflow.snapshot.SnapshotResolver snapshotResolver;

    // ============================ 智能体 CRUD ============================

    @Override
    public PageResult<AgentDefinition> selectPage(PageQuery query, AgentDefinition q) {
        IPage<AgentDefinition> page = new Page<>(query.getPageNum(), query.getPageSize());
        IPage<AgentDefinition> result = agentMapper.selectAgentPage(page, q == null ? new AgentDefinition() : q);
        List<AgentDefinition> rows = result.getRecords();
        if (rows != null) {
            for (AgentDefinition row : rows) {
                fillTools(row);
                fillSkills(row);
                fillKnowledge(row);
            }
        }
        return PageResult.of(rows, result.getTotal(), query.getPageNum(), query.getPageSize());
    }

    @Override
    public AgentDefinition selectDetail(Long agentId) {
        if (agentId == null) {
            throw new BusinessException("智能体ID不能为空");
        }
        AgentDefinition agent = agentMapper.selectDetail(agentId);
        if (agent == null) {
            throw new BusinessException("智能体不存在");
        }
        fillTools(agent);
        fillSkills(agent);
        fillKnowledge(agent);
        return agent;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int insertAgent(AgentDefinition agent) {
        if (agent == null) {
            throw new BusinessException("参数不能为空");
        }
        if (StrUtil.isBlank(agent.getAgentName())) {
            throw new BusinessException("智能体名称不能为空");
        }
        checkModeFields(agent);
        normalize(agent);
        if (StrUtil.isBlank(agent.getAgentCode())) {
            agent.setAgentCode("agent_" + IdUtil.fastSimpleUUID().substring(0, 8));
        }
        checkCodeUnique(agent);
        if (agent.getStatus() == null) {
            agent.setStatus(AgentDefinition.STATUS_DRAFT);
        }
        if (agent.getDeptId() == null) {
            agent.setDeptId(SecurityUtils.getDeptId());
        }
        if (StrUtil.isBlank(agent.getToolsJson())) {
            agent.setToolsJson("[]");
        }
        int rows = agentMapper.insert(agent);
        // 保存挂载的技能
        saveSkillBinding(agent.getAgentId(), agent.getSkillIds());
        return rows;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int updateAgent(AgentDefinition agent) {
        if (agent == null || agent.getAgentId() == null) {
            throw new BusinessException("智能体ID不能为空");
        }
        AgentDefinition exists = agentMapper.selectDetail(agent.getAgentId());
        if (exists == null) {
            throw new BusinessException("智能体不存在");
        }
        // 更新时 mode/workflowId 未传则沿用原值再校验（7.6：workflow 模式必须关联工作流）
        if (agent.getMode() == null) {
            agent.setMode(exists.getMode());
        }
        if (agent.getWorkflowId() == null && agent.getMode() != null
                && agent.getMode().equals(exists.getMode())) {
            agent.setWorkflowId(exists.getWorkflowId());
        }
        checkModeFields(agent);
        normalize(agent);
        if (StrUtil.isNotBlank(agent.getAgentCode())) {
            checkCodeUnique(agent);
        } else {
            // 未传编码时保留原值，避免被空值覆盖
            agent.setAgentCode(exists.getAgentCode());
            agent.setAgentKey(exists.getAgentCode());
        }
        int rows = agentMapper.updateById(agent);
        // 重建挂载的技能（传 null 表示不改动，传空数组表示解除全部）
        if (agent.getSkillIds() != null) {
            saveSkillBinding(agent.getAgentId(), agent.getSkillIds());
        }
        return rows;
    }

    /**
     * 模式字段校验（7.6）：workflow 模式必须关联工作流，mode 取值只允许 chat/workflow
     */
    private void checkModeFields(AgentDefinition agent) {
        if (StrUtil.isBlank(agent.getMode())) {
            agent.setMode(AgentDefinition.MODE_CHAT);
        }
        if (!AgentDefinition.MODE_CHAT.equals(agent.getMode())
                && !AgentDefinition.MODE_WORKFLOW.equals(agent.getMode())) {
            throw new BusinessException("模式取值非法，仅支持 chat / workflow");
        }
        if (AgentDefinition.MODE_WORKFLOW.equals(agent.getMode()) && agent.getWorkflowId() == null) {
            throw new BusinessException("workflow 模式智能体必须关联一个工作流");
        }
    }

    /**
     * 保存智能体与技能的绑定关系
     */
    private void saveSkillBinding(Long agentId, List<Long> skillIds) {
        try {
            skillService.bindSkills(
                    com.aip.platform.skill.entity.SkillBinding.BizType.AGENT, agentId, skillIds);
        } catch (Exception e) {
            log.warn("保存智能体技能绑定失败 agentId={}: {}", agentId, e.getMessage());
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int deleteAgents(List<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return 0;
        }
        // 级联清理会话与消息，避免留下孤儿数据
        for (Long agentId : ids) {
            List<Long> convIds = conversationMapper.selectConvIdsByAgentId(agentId);
            if (convIds != null && !convIds.isEmpty()) {
                messageMapper.deleteByConvIds(convIds);
                conversationMapper.deleteByIds(convIds);
            }
            // 级联删除版本快照（versioning spec：删除智能体级联删快照）
            agentVersionMapper.delete(new LambdaQueryWrapper<com.aip.platform.agent.entity.AgentDefinitionVersion>()
                    .eq(com.aip.platform.agent.entity.AgentDefinitionVersion::getAgentId, agentId));
        }
        return agentMapper.deleteByIds(ids);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int changeStatus(Long agentId, Integer status) {
        if (agentId == null) {
            throw new BusinessException("智能体ID不能为空");
        }
        if (status == null || status < AgentDefinition.STATUS_DRAFT || status > AgentDefinition.STATUS_DISABLED) {
            throw new BusinessException("状态值非法");
        }
        AgentDefinition agent = new AgentDefinition();
        agent.setAgentId(agentId);
        agent.setStatus(status);
        return agentMapper.updateById(agent);
    }

    /**
     * 发布智能体（versioning spec）：冻结完整配置快照
     *
     * <p>config_json 收录模型/提示词/开场白/参数覆盖/工具/知识库/技能/模式/工作流绑定，
     * 运行时由 SnapshotResolver 展开覆盖草稿。</p>
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public int publish(Long agentId, String changeLog) {
        if (agentId == null) {
            throw new BusinessException("智能体ID不能为空");
        }
        AgentDefinition exists = agentMapper.selectById(agentId);
        if (exists == null) {
            throw new BusinessException("智能体不存在");
        }
        // workflow 模式必须关联工作流（后续 WorkflowModeRunner 依赖）
        if (AgentDefinition.MODE_WORKFLOW.equals(exists.getMode()) && exists.getWorkflowId() == null) {
            throw new BusinessException("workflow 模式智能体必须关联一个工作流");
        }
        // 审核开关开启：发布变为提交审核（PENDING，不生成快照，approve 时再真正发布）
        if (auditEnabled) {
            AgentDefinition pending = new AgentDefinition();
            pending.setAgentId(agentId);
            pending.setAuditStatus("PENDING");
            return agentMapper.updateById(pending);
        }
        int newVersion = 1;
        // 已有历史快照时递增（published_version 可能被下线清 0，按 max(version) 计算）
        com.aip.platform.agent.entity.AgentDefinitionVersion latest =
                agentVersionMapper.selectOne(
                        new LambdaQueryWrapper<com.aip.platform.agent.entity.AgentDefinitionVersion>()
                                .eq(com.aip.platform.agent.entity.AgentDefinitionVersion::getAgentId, agentId)
                                .orderByDesc(com.aip.platform.agent.entity.AgentDefinitionVersion::getVersion)
                                .last("LIMIT 1"));
        if (latest != null && latest.getVersion() != null) {
            newVersion = latest.getVersion() + 1;
        }

        com.aip.platform.agent.entity.AgentDefinitionVersion snap =
                new com.aip.platform.agent.entity.AgentDefinitionVersion();
        snap.setAgentId(agentId);
        snap.setVersion(newVersion);
        snap.setConfigJson(buildAgentConfigJson(exists));
        snap.setChangeLog(StrUtil.isNotBlank(changeLog) ? changeLog : "发布 v" + newVersion);
        snap.setPublishBy(SecurityUtils.getUsername());
        snap.setPublishTime(LocalDateTime.now());
        agentVersionMapper.insert(snap);

        AgentDefinition update = new AgentDefinition();
        update.setAgentId(agentId);
        update.setStatus(AgentDefinition.STATUS_PUBLISHED);
        update.setPublishedVersion(newVersion);
        return agentMapper.updateById(update);
    }

    /** 组装智能体完整配置快照 JSON（versioning spec：Agent snapshot fields） */
    private String buildAgentConfigJson(AgentDefinition agent) {
        Map<String, Object> config = new LinkedHashMap<>();
        config.put("modelId", agent.getModelId());
        config.put("systemPrompt", agent.getSystemPrompt());
        config.put("prologue", agent.getPrologue());
        config.put("temperature", agent.getTemperature());
        config.put("maxTokens", agent.getMaxTokens());
        config.put("tools", agent.getToolsJson());
        config.put("knowledgeIds", agent.getKnowledgeIds());
        config.put("variables", agent.getVariables());
        config.put("mode", agent.getMode());
        config.put("workflowId", agent.getWorkflowId());
        config.put("skillIds", loadAgentSkillIds(agent.getAgentId()));
        try {
            return objectMapper.writeValueAsString(config);
        } catch (Exception e) {
            throw new BusinessException("智能体快照序列化失败：" + e.getMessage());
        }
    }

    /** 读取智能体当前挂载的技能ID（快照需要） */
    private List<Long> loadAgentSkillIds(Long agentId) {
        try {
            List<Long> ids = skillService.selectSkillIdsByBiz(
                    com.aip.platform.skill.entity.SkillBinding.BizType.AGENT, agentId);
            return ids == null ? new ArrayList<>() : ids;
        } catch (Exception e) {
            log.warn("发布快照读取技能列表失败 agentId={}：{}", agentId, e.getMessage());
            return new ArrayList<>();
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int unpublish(Long agentId) {
        if (agentId == null) {
            throw new BusinessException("智能体ID不能为空");
        }
        AgentDefinition exists = agentMapper.selectById(agentId);
        if (exists == null) {
            throw new BusinessException("智能体不存在");
        }
        if (exists.getPublishedVersion() == null) {
            throw new BusinessException("智能体从未发布，无需下线");
        }
        AgentDefinition update = new AgentDefinition();
        update.setAgentId(agentId);
        update.setPublishedVersion(0);
        return agentMapper.updateById(update);
    }

    // ============================ 对话 ============================

    @Override
    public AgentReplyDTO chat(Long agentId, Long conversationId, String content) {
        // 1. 预处理：校验智能体与会话、落库用户消息、解析快照、加载模型
        ChatContext ctx = prepareContext(agentId, conversationId, content);

        // 2. 委托对应模式 Runner（D6：循环与持久化在 runtime 层，本类只做编排）
        AgentReplyDTO dto;
        if (ctx.getSnapshot().isWorkflowMode()) {
            dto = workflowModeRunner.run(ctx.getSnapshot(), ctx.getConversation(),
                    content, ctx.getState());
        } else {
            dto = chatModeRunner.run(ctx.getSnapshot(), ctx.getModel(), ctx.getConversation(),
                    content, ctx.getState(), null);
        }

        // 3. 失败分支转业务异常（消息已由 Runner 落库）
        if (dto != null && Boolean.FALSE.equals(dto.getSuccess())) {
            throw new BusinessException("智能体调用失败: " + dto.getErrorMsg());
        }
        return dto;
    }

    @Override
    public Flux<String> chatStream(Long agentId, Long conversationId, String content) {
        ChatContext ctx = prepareContext(agentId, conversationId, content);

        // 7.7 事件化流式：工具阶段推 tool_start/tool_end，最终答案阶段推 text_delta，
        // 结束推 done（携带消息ID），出错推 error 后仍以 done 收口（连接正常关闭）。
        // workflow 模式无增量语义（输出是一次性产物），同步跑完把回复整体作为事件推流。
        return Flux.<String>create(sink -> {
            AgentStreamEvents events = new AgentStreamEvents(objectMapper);
            try {
                AgentReplyDTO dto;
                if (ctx.getSnapshot().isWorkflowMode()) {
                    dto = workflowModeRunner.run(ctx.getSnapshot(), ctx.getConversation(),
                            content, ctx.getState());
                } else {
                    StreamEventListener listener =
                            new StreamEventListener(events).attach(sink);
                    dto = chatModeRunner.runStream(ctx.getSnapshot(), ctx.getModel(),
                            ctx.getConversation(), content, ctx.getState(), listener);
                }
                if (dto == null) {
                    sink.next(events.error("智能体未返回结果"));
                } else if (Boolean.FALSE.equals(dto.getSuccess())) {
                    sink.next(events.error(dto.getErrorMsg()));
                }
                sink.next(events.done(dto == null ? null : dto.getMessageId(),
                        dto == null ? "" : dto.getContent(),
                        dto == null ? null : dto.getCostMs()));
                sink.complete();
            } catch (Exception e) {
                log.error("智能体流式调用异常 agentId={}: {}", agentId, e.getMessage());
                try {
                    sink.next(events.error(e.getMessage()));
                    sink.next(events.done(null, "", null));
                } finally {
                    sink.complete();
                }
            }
        }).subscribeOn(reactor.core.scheduler.Schedulers.boundedElastic());
    }

    // ============================ 会话 / 消息 ============================

    @Override
    public PageResult<AgentConversation> selectConversations(PageQuery query, AgentConversation q) {
        IPage<AgentConversation> page = new Page<>(query.getPageNum(), query.getPageSize());
        IPage<AgentConversation> result = conversationMapper.selectConversationPage(page,
                q == null ? new AgentConversation() : q);
        return PageResult.of(result.getRecords(), result.getTotal(), query.getPageNum(), query.getPageSize());
    }

    @Override
    public PageResult<AgentMessage> selectMessages(PageQuery query, AgentMessage q) {
        AgentMessage params = q == null ? new AgentMessage() : q;
        // 前端传的是 conversationId，这里做别名归一化
        if (params.getConvId() == null && params.getConversationId() != null) {
            params.setConvId(params.getConversationId());
        }
        IPage<AgentMessage> page = new Page<>(query.getPageNum(), query.getPageSize());
        IPage<AgentMessage> result = messageMapper.selectMessagePage(page, params);
        return PageResult.of(result.getRecords(), result.getTotal(), query.getPageNum(), query.getPageSize());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int deleteConversations(List<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return 0;
        }
        messageMapper.deleteByConvIds(ids);
        return conversationMapper.deleteByIds(ids);
    }

    // ============================ 私有方法 ============================

    /**
     * 对话前的统一预处理：校验智能体与会话、落库用户消息、解析快照、加载模型与会话状态
     *
     * <p>versioning spec：智能体配置经 SnapshotResolver 解析（未发布/已下线拒绝），
     * 草稿修改不影响线上对话行为。消息组装与循环在 Runner 内完成（D6 瘦身）。</p>
     */
    private ChatContext prepareContext(Long agentId, Long conversationId, String content) {
        if (agentId == null) {
            throw new BusinessException("智能体不存在");
        }
        AgentDefinition agent = snapshotResolver.resolveAgent(agentId, false);
        if (StrUtil.isBlank(content)) {
            throw new BusinessException("发送内容不能为空");
        }

        Long convId = conversationId;
        if (convId == null) {
            convId = createConversation(agentId, content, agent.getMode());
        } else {
            AgentConversation conv = conversationMapper.selectById(convId);
            if (conv == null) {
                throw new BusinessException("会话不存在");
            }
            if (!agentId.equals(conv.getAgentId())) {
                throw new BusinessException("会话不属于该智能体");
            }
        }

        // 用户消息先落库：即便后续大模型调用失败，刷新页面也能看到这条提问
        saveUserMessage(convId, content);

        // 使用统计（7.8：use_count / last_used_time，广场与列表展示用）
        try {
            agentMapper.update(null, new LambdaUpdateWrapper<AgentDefinition>()
                    .eq(AgentDefinition::getAgentId, agentId)
                    .setSql("use_count = COALESCE(use_count, 0) + 1")
                    .set(AgentDefinition::getLastUsedTime, LocalDateTime.now()));
        } catch (Exception e) {
            log.warn("智能体使用统计更新失败 agentId={}：{}", agentId, e.getMessage());
        }

        ChatContext ctx = new ChatContext();
        ctx.setAgent(agent);
        ctx.setSnapshot(AgentSnapshot.from(agent));
        ctx.setConversation(conversationMapper.selectById(convId));
        ctx.setConvId(convId);

        // 会话状态（变量默认值兜底合并，orchestration spec: Conversation variables）
        ConversationState state = ConversationState.load(objectMapper, ctx.getConversation());
        state.mergeDefaults(agent.getVariables());
        ctx.setState(state);

        LlmModel model = llmClient.getOrLoadModel(agent.getModelId());
        ctx.setModel(model);
        return ctx;
    }

    /**
     * 新建会话，标题取提问内容的前 20 个字符，模式继承智能体编排模式
     */
    private Long createConversation(Long agentId, String content, String mode) {
        AgentConversation conv = new AgentConversation();
        conv.setAgentId(agentId);
        conv.setUserId(SecurityUtils.getUserId());
        conv.setTitle(buildTitle(content));
        conv.setMessageCount(0);
        conv.setStatus(AgentConversation.STATUS_NORMAL);
        conv.setMode(StrUtil.isNotBlank(mode) ? mode : AgentConversation.MODE_CHAT);
        LocalDateTime now = LocalDateTime.now();
        conv.setCreateTime(now);
        conv.setUpdateTime(now);
        conversationMapper.insert(conv);
        return conv.getConvId();
    }

    private String buildTitle(String content) {
        String text = content == null ? "" : content.trim().replace("\n", " ");
        return text.length() <= TITLE_MAX_LEN ? text : text.substring(0, TITLE_MAX_LEN);
    }

    /**
     * 落库用户消息
     */
    private void saveUserMessage(Long convId, String content) {
        AgentMessage msg = new AgentMessage();
        msg.setConvId(convId);
        msg.setRole(AgentMessage.ROLE_USER);
        msg.setContent(content);
        msg.setTokens(0);
        msg.setCostMs(0);
        msg.setStatus(AgentMessage.STATUS_NORMAL);
        msg.setCreateTime(LocalDateTime.now());
        messageMapper.insert(msg);
    }

    /**
     * 会话消息数 +2（一问一答）并刷新更新时间
     */
    private void incrMessageCount(Long convId) {
        conversationMapper.update(null, new LambdaUpdateWrapper<AgentConversation>()
                .eq(AgentConversation::getConvId, convId)
                .setSql("message_count = message_count + 2")
                .set(AgentConversation::getUpdateTime, LocalDateTime.now()));
    }

    /**
     * 别名归一化：agentKey -&gt; agentCode、tools 数组 -&gt; toolsJson
     */
    private void normalize(AgentDefinition agent) {
        if (agent == null) {
            return;
        }
        if (StrUtil.isNotBlank(agent.getAgentKey()) && StrUtil.isBlank(agent.getAgentCode())) {
            agent.setAgentCode(agent.getAgentKey());
        }
        if (StrUtil.isBlank(agent.getAgentKey()) && StrUtil.isNotBlank(agent.getAgentCode())) {
            agent.setAgentKey(agent.getAgentCode());
        }
        if (agent.getTools() != null && !agent.getTools().isEmpty()) {
            agent.setToolsJson(toJson(agent.getTools()));
        }
        // 知识库：前端传数组，落库为逗号分隔字符串；传空数组表示解除绑定
        if (agent.getKnowledgeBaseIds() != null) {
            List<Long> ids = agent.getKnowledgeBaseIds().stream().filter(java.util.Objects::nonNull).toList();
            agent.setKnowledgeIds(ids.isEmpty() ? "" : ids.stream().map(String::valueOf)
                    .collect(java.util.stream.Collectors.joining(",")));
        }
    }

    /**
     * 反序列化 toolsJson，供前端直接使用数组
     */
    private void fillTools(AgentDefinition agent) {
        if (agent == null || StrUtil.isBlank(agent.getToolsJson())) {
            if (agent != null) {
                agent.setToolCount(0);
            }
            return;
        }
        try {
            // 7.8：兼容三种形态（[toolId] / [{type,refId}] / 旧 ["toolCode"]），
            // 数量统一按数组元素个数回填；字符串数组形态同时回填给前端 tools 字段
            JsonNode arr = objectMapper.readTree(agent.getToolsJson());
            if (arr.isArray()) {
                agent.setToolCount(arr.size());
                boolean allStrings = true;
                for (JsonNode item : arr) {
                    if (!item.isTextual()) {
                        allStrings = false;
                        break;
                    }
                }
                if (allStrings) {
                    agent.setTools(objectMapper.readValue(agent.getToolsJson(),
                            new TypeReference<List<String>>() {
                            }));
                }
            }
        } catch (Exception e) {
            log.debug("解析工具配置失败 agentId={}: {}", agent.getAgentId(), e.getMessage());
        }
    }

    /**
     * 回填智能体挂载的技能ID与技能名称，供前端回显
     */
    private void fillSkills(AgentDefinition agent) {
        if (agent == null || agent.getAgentId() == null) {
            return;
        }
        try {
            List<Long> ids = skillService.selectSkillIdsByBiz(
                    com.aip.platform.skill.entity.SkillBinding.BizType.AGENT, agent.getAgentId());
            agent.setSkillIds(ids == null ? new ArrayList<Long>() : ids);
            if (ids != null && !ids.isEmpty()) {
                List<com.aip.platform.skill.entity.Skill> skills = skillService.selectByBiz(
                        com.aip.platform.skill.entity.SkillBinding.BizType.AGENT, agent.getAgentId());
                if (skills != null && !skills.isEmpty()) {
                    agent.setSkillNames(skills.stream()
                            .map(s -> s.getSkillName())
                            .collect(Collectors.joining("、")));
                }
            }
        } catch (Exception e) {
            log.debug("加载智能体技能失败 agentId={}: {}", agent.getAgentId(), e.getMessage());
        }
    }

    /** 解析 "1,2" / "[1,2]" / "[1, 2]" 形式的 ID 列表（fillKnowledge 回显用） */
    private List<Long> parseIdList(String raw) {
        if (StrUtil.isBlank(raw)) {
            return List.of();
        }
        String s = raw.trim().replaceAll("[\\[\\]\"']", "");
        List<Long> ids = new ArrayList<>();
        for (String part : s.split("[,，\\s]+")) {
            String t = part.trim();
            if (t.isEmpty()) {
                continue;
            }
            try {
                long v = Long.parseLong(t);
                if (v > 0) {
                    ids.add(v);
                }
            } catch (NumberFormatException ignored) {
                // 忽略非法项，避免一条脏数据让整个列表回显失败
            }
        }
        return ids;
    }

    /** 回填智能体绑定的知识库（数组 + 名称），供前端表单回显 */
    private void fillKnowledge(AgentDefinition agent) {
        if (agent == null) {
            return;
        }
        List<Long> ids = parseIdList(agent.getKnowledgeIds());
        agent.setKnowledgeBaseIds(ids);
        if (ids.isEmpty()) {
            return;
        }
        try {
            List<String> names = new ArrayList<>();
            for (Long id : ids) {
                try {
                    com.aip.platform.knowledge.entity.KnowledgeBase b = knowledgeBaseService.selectDetail(id);
                    if (b != null) {
                        names.add(b.getBaseName());
                    }
                } catch (Exception ignored) {
                    // 单个知识库被删不影响其余
                }
            }
            agent.setKnowledgeNames(String.join("、", names));
        } catch (Exception e) {
            log.debug("加载智能体知识库失败 agentId={}: {}", agent.getAgentId(), e.getMessage());
        }
    }

    private String toJson(List<String> tools) {
        try {
            return objectMapper.writeValueAsString(tools);
        } catch (Exception e) {
            log.warn("序列化工具配置失败: {}", e.getMessage());
            return "[]";
        }
    }

    /**
     * 校验编码唯一性
     */
    private void checkCodeUnique(AgentDefinition agent) {
        LambdaQueryWrapper<AgentDefinition> wrapper = new LambdaQueryWrapper<AgentDefinition>()
                .eq(AgentDefinition::getAgentCode, agent.getAgentCode());
        if (agent.getAgentId() != null) {
            wrapper.ne(AgentDefinition::getAgentId, agent.getAgentId());
        }
        if (agentMapper.selectCount(wrapper) > 0) {
            throw new BusinessException("智能体编码[" + agent.getAgentCode() + "]已存在");
        }
    }

    private String truncate(String text, int max) {
        if (text == null) {
            return null;
        }
        return text.length() <= max ? text : text.substring(0, max);
    }

    /**
     * 一次对话的上下文快照（D6：只承载编排入口需要的数据，循环细节在 Runner 内）
     */
    @Data
    private static class ChatContext {

        private AgentDefinition agent;

        /** 运行时只读快照（决定 chat/workflow 模式与工具绑定） */
        private AgentSnapshot snapshot;

        private AgentConversation conversation;

        private ConversationState state;

        private LlmModel model;

        private Long convId;
    }
}
