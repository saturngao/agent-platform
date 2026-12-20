package com.aip.platform.wiki.service;

import com.aip.platform.wiki.entity.WikiAttachment;
import org.springframework.web.multipart.MultipartFile;

import java.nio.file.Path;
import java.util.List;

/**
 * Wiki 附件服务
 */
public interface IWikiAttachmentService {

    /** 某页面的附件列表（元数据 + 上传人名；读权限校验） */
    List<WikiAttachment> selectByPage(Long pageId);

    /**
     * 上传附件（单文件 60MB / 单次请求合计 120MB 校验；uuid 存储名落
     * uploads/wiki/{spaceId}/{pageId}/，文件名仅存元数据；usage 区分 INLINE/FILE）
     */
    List<WikiAttachment> upload(Long spaceId, Long pageId, String usage,
                                List<MultipartFile> files);

    /** 校验附件可见并返回元数据（下载/查看用，按 ID 查库，不信任任何用户输入路径） */
    WikiAttachment requireAttachment(Long attachmentId);

    /** 依据元数据解析落盘文件（目录穿越防护） */
    Path resolveFile(WikiAttachment attachment);

    /** 附件访问地址（内嵌图片 src 用，站内相对路径） */
    String viewUrl(Long attachmentId);

    /** 逻辑删除附件（需 wiki:attach:remove 权限 + requireWrite，由 Service 判定） */
    int removeAttachment(Long attachmentId);
}
