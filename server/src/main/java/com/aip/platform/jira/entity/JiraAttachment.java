package com.aip.platform.jira.entity;

import com.aip.platform.common.BaseEntity;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * JIRA Issue 附件（数据库仅存元数据，文件按 uuid 存储名落盘）
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("jira_attachment")
public class JiraAttachment extends BaseEntity {

    private static final long serialVersionUID = 1L;

    @TableId(value = "attachment_id", type = IdType.AUTO)
    private Long attachmentId;

    /** 所属 Issue */
    private Long issueId;

    /** 原始文件名（仅元数据保留，下载时展示） */
    private String fileName;

    /** 存储相对路径：jira/{projectId}/{issueId}/{uuid}.{ext}（服务端生成，不接受用户输入） */
    private String storePath;

    /** 文件大小（字节） */
    private Long fileSize;

    /** MIME 类型 */
    private String contentType;

    /** 0 正常 2 删除（逻辑删除） */
    @TableLogic(value = "0", delval = "2")
    private Integer delFlag = 0;

    // ==================== 非数据库字段 ====================

    /** 上传人展示名（联查 sys_user） */
    @TableField(exist = false)
    private String uploaderName;
}
