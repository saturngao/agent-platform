package com.aip.platform.wiki.service.impl;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import com.aip.platform.common.BusinessException;
import com.aip.platform.wiki.WikiConstants;
import com.aip.platform.wiki.entity.WikiAttachment;
import com.aip.platform.wiki.entity.WikiPage;
import com.aip.platform.wiki.file.WikiAttachmentStore;
import com.aip.platform.wiki.mapper.WikiAttachmentMapper;
import com.aip.platform.wiki.mapper.WikiPageMapper;
import com.aip.platform.wiki.service.IWikiAttachmentService;
import com.aip.platform.wiki.service.WikiAccessService;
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
 * Wiki 附件实现（design D8）
 *
 * <p>安全模型：存储名服务端生成（uuid + 白名单扩展名），store_path 不接受用户输入；
 * 下载/查看按附件 ID 查库后经 {@link WikiAttachmentStore#resolve} 白名单校验，
 * {@code ../../} 一类文件名只作为元数据保留，永不按原路径落盘；
 * 图片不走静态资源映射（绕过资源级判定会泄露 PRIVATE 空间图片）。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class WikiAttachmentServiceImpl implements IWikiAttachmentService {

    private final WikiAttachmentMapper attachmentMapper;
    private final WikiPageMapper pageMapper;
    private final WikiAccessService accessService;
    private final WikiAttachmentStore store;

    @Override
    public List<WikiAttachment> selectByPage(Long pageId) {
        WikiPage page = requireVisiblePage(pageId);
        return attachmentMapper.selectByPage(pageId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public List<WikiAttachment> upload(Long spaceId, Long pageId, String usage,
                                       List<MultipartFile> files) {
        if (spaceId == null || pageId == null) {
            throw new BusinessException("空间与页面均不能为空");
        }
        if (CollUtil.isEmpty(files)) {
            throw new BusinessException("请选择要上传的文件");
        }
        WikiPage page = pageMapper.selectBrief(pageId);
        if (page == null || !page.getSpaceId().equals(spaceId)) {
            throw new BusinessException("页面不存在或不属于该空间");
        }
        // 上传与删除经 requireWrite（GUEST 与非成员拒绝）
        accessService.requireWrite(spaceId);

        String usageType = StrUtil.blankToDefault(usage, WikiConstants.USAGE_FILE);
        if (!WikiConstants.USAGE_INLINE.equals(usageType) && !WikiConstants.USAGE_FILE.equals(usageType)) {
            throw new BusinessException("附件用途仅支持 INLINE / FILE");
        }

        // 大小校验：单文件 60MB + 单次请求合计 120MB（与全局 multipart 配置一致）
        long total = 0;
        for (MultipartFile file : files) {
            if (file.getSize() > WikiConstants.MAX_ATTACHMENT_SIZE) {
                throw new BusinessException("上传失败：" + file.getOriginalFilename()
                        + " 超过单文件大小限制（60MB）");
            }
            total += file.getSize();
        }
        if (total > WikiConstants.MAX_ATTACHMENT_REQUEST_SIZE) {
            throw new BusinessException("上传失败：单次请求附件合计超过 120MB 限制");
        }

        List<WikiAttachment> saved = new ArrayList<>(files.size());
        for (MultipartFile file : files) {
            WikiAttachment attachment = new WikiAttachment();
            attachment.setSpaceId(spaceId);
            attachment.setPageId(pageId);
            attachment.setUsageType(usageType);
            attachment.setFileName(truncateFileName(file.getOriginalFilename()));
            try (InputStream in = file.getInputStream()) {
                // 存储名服务端生成，文件名不参与路径构造（穿越防御）
                attachment.setStorePath(store.save(spaceId, pageId,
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
    public WikiAttachment requireAttachment(Long attachmentId) {
        if (attachmentId == null) {
            throw new BusinessException("附件 ID 不能为空");
        }
        WikiAttachment attachment = attachmentMapper.selectById(attachmentId);
        if (attachment == null) {
            throw new BusinessException("附件不存在或已被删除");
        }
        // 下载/查看走登录态：校验当前用户可读所属页面空间
        requireVisiblePage(attachment.getPageId());
        return attachment;
    }

    @Override
    public Path resolveFile(WikiAttachment attachment) {
        Path path = store.resolve(attachment.getStorePath());
        if (!Files.isReadable(path)) {
            throw new BusinessException("附件文件不存在或不可读");
        }
        return path;
    }

    @Override
    public String viewUrl(Long attachmentId) {
        return "/api/wiki/attachment/view/" + attachmentId;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int removeAttachment(Long attachmentId) {
        WikiAttachment attachment = attachmentMapper.selectById(attachmentId);
        if (attachment == null) {
            throw new BusinessException("附件不存在或已被删除");
        }
        accessService.requireWrite(attachment.getSpaceId());
        return attachmentMapper.deleteById(attachmentId);
    }

    // ==================== 私有辅助 ====================

    /** 页面可见性（经空间读权限判定；不可见视同不存在） */
    private WikiPage requireVisiblePage(Long pageId) {
        WikiPage page = pageMapper.selectBrief(pageId);
        if (page == null) {
            throw new BusinessException("页面不存在或已被删除");
        }
        accessService.requireRead(page.getSpaceId());
        return page;
    }

    /** 原始文件名截断（DDL VARCHAR(255)） */
    private static String truncateFileName(String name) {
        String n = StrUtil.blankToDefault(name, "unnamed");
        return n.length() > 255 ? n.substring(0, 255) : n;
    }
}
