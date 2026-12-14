package com.aip.platform.jira.service.impl;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import com.aip.platform.common.BusinessException;
import com.aip.platform.common.SecurityUtils;
import com.aip.platform.jira.JiraConstants;
import com.aip.platform.jira.entity.JiraAttachment;
import com.aip.platform.jira.entity.JiraIssue;
import com.aip.platform.jira.file.JiraAttachmentStore;
import com.aip.platform.jira.mapper.JiraAttachmentMapper;
import com.aip.platform.jira.mapper.JiraIssueMapper;
import com.aip.platform.jira.service.IJiraAttachmentService;
import com.aip.platform.jira.service.IJiraProjectService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * JIRA Issue 附件实现（design D9）
 *
 * <p>安全模型：存储名服务端生成（uuid + 白名单扩展名），store_path 不接受用户输入；
 * 下载按附件 ID 查库后经 {@link JiraAttachmentStore#resolve} 白名单校验，
 * {@code ../../} 一类文件名只作为元数据保留，永不按原路径落盘。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class JiraAttachmentServiceImpl implements IJiraAttachmentService {

    private final JiraAttachmentMapper attachmentMapper;
    private final JiraIssueMapper issueMapper;
    private final IJiraProjectService projectService;
    private final JiraAttachmentStore store;

    @Override
    public List<JiraAttachment> selectByIssue(Long issueId) {
        requireVisibleIssue(issueId);
        return attachmentMapper.selectByIssue(issueId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public List<JiraAttachment> upload(Long issueId, List<MultipartFile> files) {
        if (issueId == null) {
            throw new BusinessException("Issue ID 不能为空");
        }
        if (CollUtil.isEmpty(files)) {
            throw new BusinessException("请选择要上传的文件");
        }
        JiraIssue issue = requireVisibleIssue(issueId);
        projectService.assertIssueWritable(issue.getProjectId());

        // 大小校验：单文件 60MB + 单次请求合计 120MB（与全局 multipart 配置一致）
        long total = 0;
        for (MultipartFile file : files) {
            if (file.getSize() > JiraConstants.MAX_ATTACHMENT_SIZE) {
                throw new BusinessException("上传失败：" + file.getOriginalFilename()
                        + " 超过单文件大小限制（60MB）");
            }
            total += file.getSize();
        }
        if (total > JiraConstants.MAX_ATTACHMENT_REQUEST_SIZE) {
            throw new BusinessException("上传失败：单次请求附件合计超过 120MB 限制");
        }

        List<JiraAttachment> saved = new ArrayList<>(files.size());
        for (MultipartFile file : files) {
            JiraAttachment attachment = new JiraAttachment();
            attachment.setIssueId(issueId);
            attachment.setFileName(truncateFileName(file.getOriginalFilename()));
            try (InputStream in = file.getInputStream()) {
                // 存储名服务端生成，文件名不参与路径构造（穿越防御）
                attachment.setStorePath(store.save(issue.getProjectId(), issueId,
                        file.getOriginalFilename(), in));
            } catch (IOException e) {
                throw new BusinessException("读取上传文件失败：" + e.getMessage());
            }
            attachment.setFileSize(file.getSize());
            attachment.setContentType(file.getContentType());
            attachmentMapper.insert(attachment);
            saved.add(attachment);
        }
        return saved;
    }

    @Override
    public JiraAttachment requireAttachment(Long attachmentId) {
        if (attachmentId == null) {
            throw new BusinessException("附件 ID 不能为空");
        }
        JiraAttachment attachment = attachmentMapper.selectById(attachmentId);
        if (attachment == null) {
            throw new BusinessException("附件不存在或已被删除");
        }
        // 下载走登录态：校验当前用户可见所属 Issue
        requireVisibleIssue(attachment.getIssueId());
        return attachment;
    }

    @Override
    public Path resolveFile(JiraAttachment attachment) {
        Path path = store.resolve(attachment.getStorePath());
        if (!Files.isReadable(path)) {
            throw new BusinessException("附件文件不存在或不可读");
        }
        return path;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int removeAttachment(Long attachmentId) {
        JiraAttachment attachment = requireAttachment(attachmentId);
        return attachmentMapper.deleteById(attachment.getAttachmentId());
    }

    // ==================== 私有辅助 ====================

    /** Issue 可见性（三参数数据权限；不可见视同不存在） */
    private JiraIssue requireVisibleIssue(Long issueId) {
        JiraIssue q = new JiraIssue();
        q.setIssueId(issueId);
        List<JiraIssue> rows = issueMapper.selectIssueList(q,
                SecurityUtils.isSuperAdmin(), SecurityUtils.getUserId());
        if (rows.isEmpty()) {
            throw new BusinessException("Issue 不存在或已被删除");
        }
        return rows.get(0);
    }

    /** 原始文件名截断（DDL VARCHAR(255)） */
    private static String truncateFileName(String name) {
        String n = StrUtil.blankToDefault(name, "unnamed");
        return n.length() > 255 ? n.substring(0, 255) : n;
    }
}
