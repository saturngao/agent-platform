package com.aip.platform.wiki.dto;

import lombok.Data;

import java.io.InputStream;

/**
 * 附件下载出参：原始文件名 + 原始内容类型 + 文件流
 */
@Data
public class WikiAttachmentDownloadDTO {

    /** 附件ID */
    private Long attachmentId;

    /** 原始文件名（用于 Content-Disposition） */
    private String fileName;

    /** 上传时的原始内容类型（用于 Content-Type） */
    private String contentType;

    /** 文件字节数 */
    private Long fileSize;

    /** 文件内容流 */
    private InputStream stream;
}
