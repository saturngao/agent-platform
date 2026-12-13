package com.aip.platform.wiki.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * 知识文档-附件
 *
 * <p>显式声明审计字段与逻辑删除字段，不继承 BaseEntity，不复用 knowledge 域任何类。
 * 附件只以文件形式管理：数据库保存元数据，二进制内容落在 {@code platform.wiki.dir} 下，
 * 页面正文不内联任何二进制内容。</p>
 */
@Data
@TableName("wiki_attachment")
public class WikiAttachment {

    @TableId(value = "attachment_id", type = IdType.AUTO)
    private Long attachmentId;

    /** 所属页面ID */
    private Long pageId;

    /** 所属空间ID */
    private Long spaceId;

    /** 原始文件名（展示与下载使用） */
    private String fileName;

    /** 磁盘存储路径（相对 platform.wiki.dir） */
    private String storedPath;

    /** 上传时的原始内容类型 */
    private String contentType;

    /** 文件字节数 */
    private Long fileSize;

    /** 文件内容哈希（SHA-256） */
    private String fileHash;

    @TableLogic(value = "0", delval = "2")
    private Integer delFlag;

    private String createBy;

    private String createTime;

    private String updateBy;

    private String updateTime;
}
