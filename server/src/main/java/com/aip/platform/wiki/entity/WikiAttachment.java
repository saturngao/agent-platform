package com.aip.platform.wiki.entity;

import com.aip.platform.common.BaseEntity;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * Wiki 页面附件（数据库仅存元数据，文件按 uuid 存储名落盘）
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("wiki_attachment")
public class WikiAttachment extends BaseEntity {

    private static final long serialVersionUID = 1L;

    @TableId(value = "attachment_id", type = IdType.AUTO)
    private Long attachmentId;

    /** 所属空间ID */
    private Long spaceId;

    /** 所属页面ID */
    private Long pageId;

    /** 用途：INLINE（内嵌图片）/ FILE（页面附件） */
    private String usageType;

    /** 原始文件名（仅元数据保留，下载时展示） */
    private String fileName;

    /** 存储相对路径：wiki/{spaceId}/{pageId}/{uuid}.{ext}（服务端生成，不接受用户输入） */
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
