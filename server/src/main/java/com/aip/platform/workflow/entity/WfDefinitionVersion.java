package com.aip.platform.workflow.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 工作流版本快照（对应表 wf_definition_version）
 *
 * <p>发布时把当前配置冻结为不可变快照，运行时始终使用快照而非草稿。
 * 快照一旦生成不允许更新，只允许查询与回滚（回滚是把快照内容写回主表草稿）。</p>
 */
@Data
@TableName("wf_definition_version")
public class WfDefinitionVersion implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(value = "version_id", type = IdType.AUTO)
    private Long versionId;

    /** 定义ID */
    private Long defId;

    /** 版本号（发布时递增） */
    private Integer version;

    /** 画布快照 JSON */
    private String graphJson;

    /** 入参定义快照 JSON 数组 */
    private String inputSchema;

    /** 挂载技能ID快照 JSON 数组 */
    private String skillIdsJson;

    /** 变更说明 */
    private String changeLog;

    /** 发布人 */
    private String publishBy;

    /** 发布时间 */
    private LocalDateTime publishTime;

    private LocalDateTime createTime;
}
