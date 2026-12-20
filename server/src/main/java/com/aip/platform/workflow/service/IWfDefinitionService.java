package com.aip.platform.workflow.service;

import com.aip.platform.common.PageQuery;
import com.aip.platform.common.PageResult;
import com.aip.platform.workflow.entity.WfDefinition;
import com.aip.platform.workflow.entity.WfDefinitionVersion;

import java.util.List;
import java.util.Map;

/**
 * 工作流定义服务
 */
public interface IWfDefinitionService {

    /**
     * 分页查询流程定义
     *
     * @param query 分页参数
     * @param def   查询条件：defName / defCode(或defKey) / category / status / beginTime / endTime
     * @return 分页结果
     */
    PageResult<WfDefinition> selectPage(PageQuery query, WfDefinition def);

    /**
     * 查询详情（含画布对象 graph）
     *
     * @param defId 定义ID
     * @return 流程定义，不存在返回 null
     */
    WfDefinition selectDetail(Long defId);

    /**
     * 新增流程定义
     *
     * @param def 流程定义（前端传的 defKey 会自动映射到 defCode）
     * @return 影响行数
     */
    int insertDefinition(WfDefinition def);

    /**
     * 修改流程定义
     *
     * @param def 流程定义
     * @return 影响行数
     */
    int updateDefinition(WfDefinition def);

    /**
     * 批量物理删除流程定义
     *
     * @param defIds 定义ID集合
     * @return 影响行数
     */
    int deleteDefinitions(List<Long> defIds);

    /**
     * 发布流程（versioning spec）：事务内生成不可变快照 + 递增 version + 更新 published_version
     *
     * @param defId     定义ID
     * @param changeLog 变更说明（可空）
     * @return 新版本号
     */
    int publish(Long defId, String changeLog);

    /**
     * 下线流程：清空 published_version（保留历史快照），调用方按「已下线」拒绝
     *
     * @param defId 定义ID
     * @return 影响行数
     */
    int unpublish(Long defId);

    /**
     * 版本历史（按版本号倒序）
     *
     * @param defId 定义ID
     * @return 快照列表
     */
    List<WfDefinitionVersion> selectVersions(Long defId);

    /**
     * 查看指定版本快照
     *
     * @param defId   定义ID
     * @param version 版本号
     * @return 快照，不存在抛业务异常
     */
    WfDefinitionVersion selectVersion(Long defId, Integer version);

    /**
     * 回滚：把指定版本快照内容写回主表草稿（graph_json/input_schema/技能绑定），不改 published_version
     *
     * @param defId   定义ID
     * @param version 版本号
     * @return 影响行数
     */
    int rollback(Long defId, Integer version);

    /**
     * 执行一次流程（versioning spec：默认走已发布快照；draft=true 为设计器试运行读草稿）
     *
     * @param defId  定义ID
     * @param params 入参
     * @param draft  true=试运行（结果标记 draftRun）
     * @return {instanceId, status, output, costMs, defVersion, draftRun}（失败时额外返回 errorMsg）
     */
    Map<String, Object> execute(Long defId, Map<String, Object> params, boolean draft);

    /**
     * 调试执行（11.9 设计器）：从指定节点开始运行，或单节点调试。
     *
     * @param startNodeId 起始节点 ID（画布节点 id）；单节点调试时即目标节点
     * @param singleNode  true = 只执行该节点（结果附 nodeRun）；false = 从该节点起执行可达子图
     */
    Map<String, Object> execute(Long defId, Map<String, Object> params, boolean draft,
                                 String startNodeId, boolean singleNode);

    /**
     * 异步执行并立即返回实例句柄（11.10 设计器实时可视化）：
     * 返回 {instanceId, status, draftRun}，节点状态经 SSE 事件流推送。
     */
    Map<String, Object> executeDetached(Long defId, Map<String, Object> params, boolean draft,
                                        String startNodeId, boolean singleNode);
}
