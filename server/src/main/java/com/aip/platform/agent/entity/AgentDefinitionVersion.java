package com.aip.platform.agent.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 智能体版本快照（对应表 agent_definition_version）
 *
 * <p>发布时冻结完整配置（config_json），运行时使用快照。快照不可变。</p>
 */
@Data
@TableName("agent_definition_version")
public class AgentDefinitionVersion implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(value = "version_id", type = IdType.AUTO)
    private Long versionId;

    /** 智能体ID */
    private Long agentId;

    /** 版本号（发布时递增） */
    private Integer version;

    /** 智能体完整配置快照 JSON（模型/提示词/工具/知识库/技能/模式/工作流） */
    private String configJson;

    /** 变更说明 */
    private String changeLog;

    /** 发布人 */
    private String publishBy;

    /** 发布时间 */
    private LocalDateTime publishTime;

    private LocalDateTime createTime;
}
