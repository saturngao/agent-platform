package com.aip.platform.workflow.service.impl;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import com.aip.platform.common.BusinessException;
import com.aip.platform.common.PageQuery;
import com.aip.platform.common.PageResult;
import com.aip.platform.common.SecurityUtils;
import com.aip.platform.workflow.dto.GraphDef;
import com.aip.platform.workflow.engine.WorkflowEngine;
import com.aip.platform.workflow.entity.WfDefinition;
import com.aip.platform.workflow.entity.WfDefinitionVersion;
import com.aip.platform.workflow.entity.WfInstance;
import com.aip.platform.workflow.entity.WfNodeRun;
import com.aip.platform.workflow.mapper.WfDefinitionMapper;
import com.aip.platform.workflow.mapper.WfDefinitionVersionMapper;
import com.aip.platform.workflow.service.IWfDefinitionService;
import com.aip.platform.workflow.snapshot.SnapshotResolver;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 工作流定义服务实现
 */
@Slf4j
@Service
public class WfDefinitionServiceImpl extends ServiceImpl<WfDefinitionMapper, WfDefinition>
        implements IWfDefinitionService {

    private final ObjectMapper objectMapper;

    private final WorkflowEngine workflowEngine;

    /** 技能服务：用于读写工作流挂载的技能 */
    private final com.aip.platform.skill.service.ISkillService skillService;

    /** 版本快照 Mapper */
    private final WfDefinitionVersionMapper versionMapper;

    /** 快照解析器：运行入口统一从这里取执行配置 */
    private final SnapshotResolver snapshotResolver;

    /** 节点运行记录 Mapper（单节点调试结果读取，11.9） */
    private final com.aip.platform.workflow.mapper.WfNodeRunMapper nodeRunMapper;

    /** 发布审核开关（app-store spec 10.4：开启后 publish 变为提交审核） */
    @Value("${platform.publish.audit-enabled:false}")
    private boolean auditEnabled;

    public WfDefinitionServiceImpl(ObjectMapper objectMapper, WorkflowEngine workflowEngine,
                                   com.aip.platform.skill.service.ISkillService skillService,
                                   WfDefinitionVersionMapper versionMapper,
                                   SnapshotResolver snapshotResolver,
                                   com.aip.platform.workflow.mapper.WfNodeRunMapper nodeRunMapper) {
        this.objectMapper = objectMapper;
        this.workflowEngine = workflowEngine;
        this.skillService = skillService;
        this.versionMapper = versionMapper;
        this.snapshotResolver = snapshotResolver;
        this.nodeRunMapper = nodeRunMapper;
    }

    @Override
    public PageResult<WfDefinition> selectPage(PageQuery query, WfDefinition def) {
        normalize(def);
        IPage<WfDefinition> page = new Page<>(query.getPageNum(), query.getPageSize());
        List<WfDefinition> records = baseMapper.selectDefPage(page, def == null ? new WfDefinition() : def);
        // 分页插件只负责 count 与 LIMIT，记录回写由这里完成
        page.setRecords(records == null ? Collections.emptyList() : records);
        page.getRecords().forEach(this::fillSkills);
        return PageResult.of(page.getRecords(), page.getTotal(), page.getCurrent(), page.getSize());
    }

    @Override
    public WfDefinition selectDetail(Long defId) {
        if (defId == null) {
            return null;
        }
        WfDefinition def = baseMapper.selectById(defId);
        fillGraph(def);
        fillSkills(def);
        return def;
    }

    /**
     * 回填工作流挂载的技能ID与名称
     */
    private void fillSkills(WfDefinition def) {
        if (def == null || def.getDefId() == null) {
            return;
        }
        try {
            List<Long> ids = skillService.selectSkillIdsByBiz(
                    com.aip.platform.skill.entity.SkillBinding.BizType.WORKFLOW, def.getDefId());
            def.setSkillIds(ids == null ? new ArrayList<Long>() : ids);
            if (ids != null && !ids.isEmpty()) {
                List<com.aip.platform.skill.entity.Skill> skills = skillService.selectByBiz(
                        com.aip.platform.skill.entity.SkillBinding.BizType.WORKFLOW, def.getDefId());
                if (skills != null && !skills.isEmpty()) {
                    def.setSkillNames(skills.stream()
                            .map(com.aip.platform.skill.entity.Skill::getSkillName)
                            .collect(Collectors.joining("、")));
                }
            }
        } catch (Exception e) {
            log.debug("加载工作流技能失败 defId={}: {}", def.getDefId(), e.getMessage());
        }
    }

    /** 保存工作流与技能的绑定关系 */
    private void saveSkillBinding(Long defId, List<Long> skillIds) {
        try {
            skillService.bindSkills(
                    com.aip.platform.skill.entity.SkillBinding.BizType.WORKFLOW, defId, skillIds);
        } catch (Exception e) {
            log.warn("保存工作流技能绑定失败 defId={}: {}", defId, e.getMessage());
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int insertDefinition(WfDefinition def) {
        if (def == null) {
            throw new BusinessException("流程定义不能为空");
        }
        normalize(def);
        if (StrUtil.isBlank(def.getDefName())) {
            throw new BusinessException("流程名称不能为空");
        }
        if (StrUtil.isBlank(def.getDefCode())) {
            def.setDefCode("wf_" + System.currentTimeMillis());
        }
        if (!checkCodeUnique(def)) {
            throw new BusinessException("流程编码[" + def.getDefCode() + "]已存在");
        }
        if (def.getStatus() == null) {
            def.setStatus(WfDefinition.STATUS_DRAFT);
        }
        if (def.getVersion() == null) {
            def.setVersion(1);
        }
        if (def.getPublished() == null) {
            def.setPublished(0);
        }
        if (def.getDeptId() == null) {
            def.setDeptId(SecurityUtils.getDeptId());
        }
        int rows = baseMapper.insert(def);
        saveSkillBinding(def.getDefId(), def.getSkillIds());
        return rows;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int updateDefinition(WfDefinition def) {
        if (def == null || def.getDefId() == null) {
            throw new BusinessException("流程定义ID不能为空");
        }
        WfDefinition exists = baseMapper.selectById(def.getDefId());
        if (exists == null) {
            throw new BusinessException("流程定义不存在");
        }
        normalize(def);
        // 本次未传画布时保留原画布，避免把流程清空
        if (StrUtil.isBlank(def.getGraphJson())) {
            def.setGraphJson(exists.getGraphJson());
        }
        if (def.getDefCode() != null && !def.getDefCode().equals(exists.getDefCode())
                && !checkCodeUnique(def)) {
            throw new BusinessException("流程编码[" + def.getDefCode() + "]已存在");
        }
        // 4.3：保存时校验 subflow 引用链不存在环/自引用（含间接环）
        checkSubflowCycles(def.getDefId(), def.getGraphJson());
        int rows = baseMapper.updateById(def);
        // 传 null 表示本次不改动技能绑定，传空数组表示解除全部
        if (def.getSkillIds() != null) {
            saveSkillBinding(def.getDefId(), def.getSkillIds());
        }
        return rows;
    }

    // ============================ subflow 循环引用校验（4.3） ============================

    /**
     * 保存时 DFS 校验 subflow 引用链不存在环与自引用。
     *
     * <p>画布上 subflow 节点的 data.defId 指向目标流程；从当前流程出发深度遍历
     * 引用链（用已保存的草稿画布解析下游 defId，未保存的目标不跟随——发布时目标
     * 必须已发布，运行期由快照兜底），遇到自身或已访问节点即环。</p>
     */
    private void checkSubflowCycles(Long selfDefId, String graphJson) {
        if (StrUtil.isBlank(graphJson) || selfDefId == null) {
            return;
        }
        try {
            GraphDef graph = objectMapper.readValue(graphJson, GraphDef.class);
            java.util.Set<Long> visited = new java.util.HashSet<>();
            visited.add(selfDefId);
            dfsSubflowRefs(graph, selfDefId, visited, new ArrayList<>());
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            // 画布解析失败走既有必填校验路径，这里不重复报错
            log.warn("subflow 引用校验跳过（画布解析失败）：{}", e.getMessage());
        }
    }

    /** 深度遍历：当前画布的每个 subflow defId → 查目标草稿画布 → 递归 */
    private void dfsSubflowRefs(GraphDef graph, Long selfDefId, java.util.Set<Long> visited,
                                List<String> path) {
        if (graph == null || graph.getNodes() == null) {
            return;
        }
        for (com.aip.platform.workflow.dto.GraphNode node : graph.getNodes()) {
            if (node == null || node.getData() == null) {
                continue;
            }
            Object defIdRaw = node.getData().get("defId");
            if (defIdRaw == null || !"subflow".equalsIgnoreCase(String.valueOf(node.getType()))) {
                continue;
            }
            Long refDefId;
            try {
                refDefId = Long.parseLong(String.valueOf(defIdRaw).trim());
            } catch (NumberFormatException ignored) {
                continue;
            }
            if (refDefId.equals(selfDefId)) {
                throw new BusinessException("子流程节点[" + node.getName() + "]指向自身工作流，禁止保存");
            }
            if (!visited.add(refDefId)) {
                throw new BusinessException("存在循环引用的子流程链：" + path + " → defId=" + refDefId);
            }
            // 目标必须已存在
            WfDefinition target = baseMapper.selectById(refDefId);
            if (target == null || StrUtil.isBlank(target.getGraphJson())) {
                continue;
            }
            try {
                GraphDef targetGraph = objectMapper.readValue(target.getGraphJson(), GraphDef.class);
                List<String> nextPath = new ArrayList<>(path);
                nextPath.add(String.valueOf(refDefId));
                dfsSubflowRefs(targetGraph, selfDefId, visited, nextPath);
            } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
                log.warn("子流程目标画布解析失败 defId={}：{}", refDefId, e.getMessage());
            }
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int deleteDefinitions(List<Long> defIds) {
        if (CollUtil.isEmpty(defIds)) {
            throw new BusinessException("请选择要删除的流程");
        }
        // 级联删除版本快照，避免留下孤儿数据
        versionMapper.delete(new LambdaQueryWrapper<WfDefinitionVersion>()
                .in(WfDefinitionVersion::getDefId, defIds));
        return baseMapper.deleteByIds(defIds);
    }

    /**
     * 发布流程（versioning spec：发布冻结不可变快照）
     *
     * <p>事务内三步：① 快照当前草稿（画布/入参/技能）写入 wf_definition_version；
     * ② 递增 version；③ published_version 指向新版本。旧快照永不更新。</p>
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public int publish(Long defId, String changeLog) {
        if (defId == null) {
            throw new BusinessException("流程定义ID不能为空");
        }
        WfDefinition exists = baseMapper.selectById(defId);
        if (exists == null) {
            throw new BusinessException("流程定义不存在");
        }
        if (StrUtil.isBlank(exists.getGraphJson())) {
            throw new BusinessException("流程画布为空，请先编排节点再发布");
        }
        // 审核开关开启：发布变为提交审核（PENDING，不生成快照，approve 时再真正发布）
        if (auditEnabled) {
            WfDefinition pending = new WfDefinition();
            pending.setDefId(defId);
            pending.setAuditStatus("PENDING");
            baseMapper.updateById(pending);
            return 0;
        }
        int newVersion = exists.getVersion() == null ? 1 : exists.getVersion() + 1;

        // 1. 生成不可变快照
        WfDefinitionVersion snap = new WfDefinitionVersion();
        snap.setDefId(defId);
        snap.setVersion(newVersion);
        snap.setGraphJson(exists.getGraphJson());
        snap.setInputSchema(exists.getInputSchema());
        snap.setSkillIdsJson(snapshotResolver.writeSkillIds(loadSkillIds(defId)));
        snap.setChangeLog(StrUtil.isNotBlank(changeLog) ? changeLog : "发布 v" + newVersion);
        snap.setPublishBy(SecurityUtils.getUsername());
        snap.setPublishTime(LocalDateTime.now());
        versionMapper.insert(snap);

        // 2/3. 递增 version + published_version 指向新快照
        WfDefinition update = new WfDefinition();
        update.setDefId(defId);
        update.setStatus(WfDefinition.STATUS_PUBLISHED);
        update.setPublished(1);
        update.setVersion(newVersion);
        update.setPublishedVersion(newVersion);
        return baseMapper.updateById(update);
    }

    /** 读取工作流当前挂载的技能ID列表（快照需要） */
    private List<Long> loadSkillIds(Long defId) {
        try {
            List<Long> ids = skillService.selectSkillIdsByBiz(
                    com.aip.platform.skill.entity.SkillBinding.BizType.WORKFLOW, defId);
            return ids == null ? new ArrayList<Long>() : ids;
        } catch (Exception e) {
            log.warn("发布快照读取技能列表失败 defId={}：{}", defId, e.getMessage());
            return new ArrayList<>();
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int unpublish(Long defId) {
        if (defId == null) {
            throw new BusinessException("流程定义ID不能为空");
        }
        WfDefinition exists = baseMapper.selectById(defId);
        if (exists == null) {
            throw new BusinessException("流程定义不存在");
        }
        if (exists.getPublishedVersion() == null) {
            throw new BusinessException("流程从未发布，无需下线");
        }
        // 下线：published_version 置 0（区分「从未发布」的 NULL），历史快照保留
        WfDefinition update = new WfDefinition();
        update.setDefId(defId);
        update.setPublished(0);
        update.setPublishedVersion(0);
        return baseMapper.updateById(update);
    }

    @Override
    public List<WfDefinitionVersion> selectVersions(Long defId) {
        if (defId == null) {
            return Collections.emptyList();
        }
        return versionMapper.selectList(new LambdaQueryWrapper<WfDefinitionVersion>()
                .eq(WfDefinitionVersion::getDefId, defId)
                .orderByDesc(WfDefinitionVersion::getVersion));
    }

    @Override
    public WfDefinitionVersion selectVersion(Long defId, Integer version) {
        if (defId == null || version == null) {
            throw new BusinessException("版本号不能为空");
        }
        WfDefinitionVersion snap = snapshotResolver.selectWorkflowSnapshot(defId, version);
        if (snap == null) {
            throw new BusinessException("版本 v" + version + " 不存在");
        }
        return snap;
    }

    /**
     * 回滚：把指定版本快照写回主表草稿，不改 published_version（versioning spec：
     * 线上仍运行最新发布版本直到再次发布）
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public int rollback(Long defId, Integer version) {
        WfDefinitionVersion snap = selectVersion(defId, version);
        WfDefinition update = new WfDefinition();
        update.setDefId(defId);
        update.setGraphJson(snap.getGraphJson());
        update.setInputSchema(snap.getInputSchema());
        int rows = baseMapper.updateById(update);
        // 技能绑定同步回滚（bindSkills 内部是先清后插，空列表=解除全部）
        try {
            skillService.bindSkills(
                    com.aip.platform.skill.entity.SkillBinding.BizType.WORKFLOW, defId,
                    snapshotResolver.parseSkillIds(snap.getSkillIdsJson()));
        } catch (Exception e) {
            log.warn("回滚同步技能绑定失败 defId={}：{}", defId, e.getMessage());
        }
        return rows;
    }

    /**
     * 执行一次流程（刻意不加事务）
     *
     * <p>原因：执行期间要等待大模型返回，可能耗时数分钟，事务会长时间占用数据库连接；
     * 且失败实例本身也要落库保留现场，不能被回滚掉。引擎内部已消化所有异常。</p>
     *
     * <p>versioning spec：draft=false 走已发布快照（草稿修改不影响线上行为）；
     * draft=true 为设计器试运行，直接读主表草稿并在结果中标记 draftRun。</p>
     */
    @Override
    public Map<String, Object> execute(Long defId, Map<String, Object> params, boolean draft) {
        return execute(defId, params, draft, null, false);
    }

    @Override
    public Map<String, Object> execute(Long defId, Map<String, Object> params, boolean draft,
                                        String startNodeId, boolean singleNode) {
        if (defId == null) {
            throw new BusinessException("流程定义ID不能为空");
        }
        WfDefinition def = snapshotResolver.resolveWorkflow(defId, draft);
        WfInstance instance = StrUtil.isBlank(startNodeId)
                ? workflowEngine.run(def, params, WfInstance.TRIGGER_MANUAL)
                : workflowEngine.runFrom(def, params, startNodeId, singleNode);
        Map<String, Object> result = buildRunResult(instance);
        result.put("draftRun", draft);
        if (singleNode && StrUtil.isNotBlank(startNodeId)) {
            // 单节点调试：附该节点的运行记录（与全流程运行中该节点的结果一致）
            result.put("nodeRun", buildNodeRunResult(instance.getInstanceId(), startNodeId));
        }
        return result;
    }

    @Override
    public Map<String, Object> executeDetached(Long defId, Map<String, Object> params, boolean draft,
                                               String startNodeId, boolean singleNode) {
        if (defId == null) {
            throw new BusinessException("流程定义ID不能为空");
        }
        WfDefinition def = snapshotResolver.resolveWorkflow(defId, draft);
        WfInstance instance = workflowEngine.runDetached(def, params,
                StrUtil.isBlank(startNodeId) ? null : startNodeId, singleNode);
        Map<String, Object> result = new LinkedHashMap<>(4);
        result.put("instanceId", instance.getInstanceId());
        result.put("status", instance.getStatus());
        result.put("draftRun", draft);
        return result;
    }

    // ============================ 内部方法 ============================

    /** 单节点调试结果：该节点的 wf_node_run（状态/输出/耗时/错误） */
    private Map<String, Object> buildNodeRunResult(Long instanceId, String nodeId) {
        try {
            WfNodeRun run = nodeRunMapper.selectOne(new LambdaQueryWrapper<WfNodeRun>()
                    .eq(WfNodeRun::getInstanceId, instanceId)
                    .eq(WfNodeRun::getNodeId, nodeId)
                    .orderByDesc(WfNodeRun::getRunId)
                    .last("LIMIT 1"));
            if (run == null) {
                return null;
            }
            Map<String, Object> out = new LinkedHashMap<>(8);
            out.put("nodeId", run.getNodeId());
            out.put("nodeName", run.getNodeName());
            out.put("nodeType", run.getNodeType());
            out.put("status", run.getStatus());
            out.put("output", parseOutput(run.getOutputData()));
            out.put("errorMsg", run.getErrorMsg());
            out.put("costMs", run.getCostMs());
            out.put("retryCount", run.getRetryCount());
            return out;
        } catch (Exception e) {
            return null;
        }
    }

    /** 组装执行结果：{instanceId, status, defVersion, output, costMs, draftRun} */
    private Map<String, Object> buildRunResult(WfInstance instance) {
        Map<String, Object> result = new LinkedHashMap<>(8);
        result.put("instanceId", instance.getInstanceId());
        result.put("status", instance.getStatus());
        result.put("defVersion", instance.getDefVersion());
        result.put("output", parseOutput(instance.getOutputData()));
        result.put("costMs", instance.getCostMs());
        if (instance.getErrorMsg() != null) {
            result.put("errorMsg", instance.getErrorMsg());
        }
        return result;
    }

    /** 出参还原：JSON 对象解成对象/数组，JSON 字符串解成字符串，失败则原样返回文本 */
    private Object parseOutput(String outputData) {
        if (StrUtil.isBlank(outputData)) {
            return null;
        }
        try {
            return objectMapper.readValue(outputData, Object.class);
        } catch (Exception ignored) {
            return outputData;
        }
    }

    /** 别名归一化：defKey -> defCode；graph -> graphJson */
    private void normalize(WfDefinition def) {
        if (def == null) {
            return;
        }
        if (StrUtil.isNotBlank(def.getDefKey()) && StrUtil.isBlank(def.getDefCode())) {
            def.setDefCode(def.getDefKey().trim());
        }
        if (StrUtil.isBlank(def.getDefKey()) && StrUtil.isNotBlank(def.getDefCode())) {
            def.setDefKey(def.getDefCode());
        }
        if (def.getGraph() != null) {
            try {
                def.setGraphJson(objectMapper.writeValueAsString(def.getGraph()));
            } catch (Exception e) {
                throw new BusinessException("画布序列化失败：" + e.getMessage());
            }
        }
    }

    /** 详情返回前把 graph_json 反序列化成 graph 对象 */
    private void fillGraph(WfDefinition def) {
        if (def == null) {
            return;
        }
        def.setDefKey(def.getDefCode());
        if (StrUtil.isBlank(def.getGraphJson())) {
            return;
        }
        try {
            def.setGraph(objectMapper.readValue(def.getGraphJson(), GraphDef.class));
        } catch (Exception e) {
            log.warn("流程[{}]画布解析失败，已按空画布返回：{}", def.getDefId(), e.getMessage());
            def.setGraph(new GraphDef());
        }
    }

    /** 流程编码唯一性校验 */
    private boolean checkCodeUnique(WfDefinition def) {
        if (def == null || StrUtil.isBlank(def.getDefCode())) {
            return true;
        }
        LambdaQueryWrapper<WfDefinition> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(WfDefinition::getDefCode, def.getDefCode());
        if (def.getDefId() != null) {
            wrapper.ne(WfDefinition::getDefId, def.getDefId());
        }
        return baseMapper.selectCount(wrapper) == 0;
    }
}
