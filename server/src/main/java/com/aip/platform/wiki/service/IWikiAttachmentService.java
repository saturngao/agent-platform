package com.aip.platform.wiki.service;

import com.aip.platform.wiki.dto.WikiAttachmentDownloadDTO;
import com.aip.platform.wiki.dto.WikiAttachmentQueryDTO;
import com.aip.platform.wiki.dto.WikiAttachmentUploadDTO;
import com.aip.platform.wiki.entity.WikiAttachment;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

/**
 * 附件服务
 */
public interface IWikiAttachmentService {

    /**
     * 上传附件：先校验（大小上限 / 扩展名白名单 / 同页同名 / 页面有效）后落盘，再写入元数据
     */
    WikiAttachment upload(WikiAttachmentUploadDTO dto, MultipartFile file);

    /**
     * 查询页面下的全部有效附件
     */
    List<WikiAttachment> listByPage(WikiAttachmentQueryDTO query);

    /**
     * 下载附件：返回原始文件名、原始内容类型与文件流
     */
    WikiAttachmentDownloadDTO download(Long attachmentId);

    /**
     * 删除附件：逻辑删除元数据并删除磁盘文件（文件缺失时静默完成）
     */
    void deleteAttachment(Long attachmentId);
}
