package com.aip.platform.jira.service;

import com.aip.platform.jira.entity.JiraAttachment;
import org.springframework.web.multipart.MultipartFile;

import java.nio.file.Path;
import java.util.List;

/**
 * JIRA Issue 附件服务
 */
public interface IJiraAttachmentService {

    /** 某 Issue 的附件元数据列表（含上传人名） */
    List<JiraAttachment> selectByIssue(Long issueId);

    /**
     * 上传附件（单文件 60MB / 单次请求合计 120MB 校验；uuid 存储名落
     * uploads/jira/{projectId}/{issueId}/，文件名仅存元数据）
     */
    List<JiraAttachment> upload(Long issueId, List<MultipartFile> files);

    /** 校验附件可见并返回元数据（下载用，按 ID 查库，不信任任何用户输入路径） */
    JiraAttachment requireAttachment(Long attachmentId);

    /** 依据元数据解析落盘文件（目录穿越防护） */
    Path resolveFile(JiraAttachment attachment);

    /** 逻辑删除附件（需 jira:attachment:remove 权限，由 Controller 注解把关） */
    int removeAttachment(Long attachmentId);
}
