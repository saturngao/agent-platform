package com.aip.platform.wiki.service.impl;

import com.aip.platform.common.BusinessException;
import com.aip.platform.wiki.dto.WikiAttachmentDownloadDTO;
import com.aip.platform.wiki.dto.WikiAttachmentQueryDTO;
import com.aip.platform.wiki.dto.WikiAttachmentUploadDTO;
import com.aip.platform.wiki.entity.WikiAttachment;
import com.aip.platform.wiki.entity.WikiPage;
import com.aip.platform.wiki.mapper.WikiAttachmentMapper;
import com.aip.platform.wiki.mapper.WikiPageMapper;
import com.aip.platform.wiki.service.IWikiAttachmentService;
import com.aip.platform.wiki.support.AttachmentRuleValidator;
import com.aip.platform.wiki.support.WikiAttachmentStore;
import com.aip.platform.wiki.support.WikiConstants;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;

/**
 * 附件服务实现
 *
 * <p>规则判定全部委托给纯逻辑组件（{@link AttachmentRuleValidator} / {@link WikiAttachmentStore}）；
 * 上传严格遵循“先校验、后落盘、再入库”，校验失败时文件目录中不产生任何文件或子目录。</p>
 */
@Service
public class WikiAttachmentServiceImpl extends ServiceImpl<WikiAttachmentMapper, WikiAttachment>
        implements IWikiAttachmentService {

    private final WikiPageMapper pageMapper;

    private final WikiAttachmentStore attachmentStore;

    private final AttachmentRuleValidator ruleValidator;

    public WikiAttachmentServiceImpl(
            WikiPageMapper pageMapper,
            @Value("${platform.wiki.dir:./data/wiki}") String dir,
            @Value("${platform.wiki.attachment-max-size:50MB}") String attachmentMaxSize,
            @Value("${platform.wiki.allowed-extensions:pdf,doc,docx,xls,xlsx,ppt,pptx,md,txt,csv,png,jpg,jpeg,zip}")
            String allowedExtensions) {
        this.pageMapper = pageMapper;
        this.attachmentStore = new WikiAttachmentStore(dir);
        this.ruleValidator = new AttachmentRuleValidator(
                AttachmentRuleValidator.parseSize(attachmentMaxSize), allowedExtensions);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public WikiAttachment upload(WikiAttachmentUploadDTO dto, MultipartFile file) {
        if (dto == null || dto.getPageId() == null) {
            throw new BusinessException("页面ID不能为空");
        }
        if (file == null || file.isEmpty()) {
            throw new BusinessException("请选择要上传的文件");
        }
        WikiPage page = requirePage(dto.getPageId());

        // ---- 校验（全部先于落盘） ----
        String originalFileName = ruleValidator.requireOriginalFileName(file.getOriginalFilename());
        ruleValidator.assertUploadAllowed(originalFileName, file.getSize());
        ruleValidator.assertNoDuplicateName(
                baseMapper.selectValidByPageId(page.getPageId()), page.getPageId(), originalFileName, null);

        // ---- 落盘 ----
        String storedPath = null;
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (InputStream in = new DigestInputStream(file.getInputStream(), digest)) {
                storedPath = attachmentStore.save(page.getSpaceId(), page.getPageId(), originalFileName, in);
            }

            WikiAttachment attachment = new WikiAttachment();
            attachment.setPageId(page.getPageId());
            attachment.setSpaceId(page.getSpaceId());
            attachment.setFileName(originalFileName);
            attachment.setStoredPath(storedPath);
            attachment.setContentType(file.getContentType());
            attachment.setFileSize(file.getSize());
            attachment.setFileHash(HexFormat.of().formatHex(digest.digest()));
            attachment.setDelFlag(0);
            baseMapper.insert(attachment);
            return attachment;
        } catch (IOException | NoSuchAlgorithmException e) {
            if (storedPath != null) {
                attachmentStore.delete(storedPath);
            }
            throw new BusinessException("保存附件失败：" + e.getMessage());
        } catch (RuntimeException e) {
            // 入库失败时清理已落盘文件，避免“磁盘有文件、库无记录”
            if (storedPath != null) {
                attachmentStore.delete(storedPath);
            }
            throw e;
        }
    }

    @Override
    public List<WikiAttachment> listByPage(WikiAttachmentQueryDTO query) {
        if (query == null || query.getPageId() == null) {
            throw new BusinessException("页面ID不能为空");
        }
        return baseMapper.selectValidByPageId(query.getPageId());
    }

    @Override
    public WikiAttachmentDownloadDTO download(Long attachmentId) {
        WikiAttachment attachment = requireAttachment(attachmentId);

        WikiAttachmentDownloadDTO download = new WikiAttachmentDownloadDTO();
        download.setAttachmentId(attachment.getAttachmentId());
        download.setFileName(attachment.getFileName());
        download.setContentType(attachment.getContentType());
        download.setFileSize(attachment.getFileSize());
        download.setStream(attachmentStore.read(attachment.getStoredPath()));
        return download;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteAttachment(Long attachmentId) {
        WikiAttachment attachment = requireAttachment(attachmentId);
        // @TableLogic 逻辑删除元数据
        baseMapper.deleteById(attachment.getAttachmentId());
        // 删除磁盘文件；文件已不存在时静默完成
        attachmentStore.delete(attachment.getStoredPath());
    }

    private WikiPage requirePage(Long pageId) {
        WikiPage page = pageMapper.selectById(pageId);
        if (page == null || (page.getDelFlag() != null && page.getDelFlag() == WikiConstants.DELETED)) {
            throw new BusinessException("页面不存在或已被删除");
        }
        return page;
    }

    private WikiAttachment requireAttachment(Long attachmentId) {
        if (attachmentId == null) {
            throw new BusinessException("附件ID不能为空");
        }
        WikiAttachment attachment = baseMapper.selectValidById(attachmentId);
        if (attachment == null) {
            throw new BusinessException("附件不存在或已被删除");
        }
        return attachment;
    }
}
