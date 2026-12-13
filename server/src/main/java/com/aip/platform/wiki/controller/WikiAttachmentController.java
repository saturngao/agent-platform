package com.aip.platform.wiki.controller;

import com.aip.platform.common.R;
import com.aip.platform.wiki.dto.WikiAttachmentDownloadDTO;
import com.aip.platform.wiki.dto.WikiAttachmentQueryDTO;
import com.aip.platform.wiki.dto.WikiAttachmentUploadDTO;
import com.aip.platform.wiki.entity.WikiAttachment;
import com.aip.platform.wiki.service.IWikiAttachmentService;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.InputStreamResource;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * 知识文档-附件接口
 */
@RestController
@RequestMapping("/api/wiki/attachment")
@RequiredArgsConstructor
public class WikiAttachmentController {

    private final IWikiAttachmentService attachmentService;

    /**
     * 上传附件（multipart：file + pageId）
     */
    @PreAuthorize("@permissionChecker.has('wiki:attachment:upload')")
    @PostMapping("/upload")
    public R<WikiAttachment> upload(@RequestParam("file") MultipartFile file,
                                    @RequestParam("pageId") Long pageId) {
        WikiAttachmentUploadDTO dto = new WikiAttachmentUploadDTO();
        dto.setPageId(pageId);
        return R.ok(attachmentService.upload(dto, file));
    }

    /**
     * 页面下的有效附件列表
     */
    @GetMapping("/list")
    public R<List<WikiAttachment>> list(@RequestParam("pageId") Long pageId) {
        WikiAttachmentQueryDTO query = new WikiAttachmentQueryDTO();
        query.setPageId(pageId);
        return R.ok(attachmentService.listByPage(query));
    }

    /**
     * 下载附件：Content-Disposition 使用原始文件名，Content-Type 逐字符等于上传时保存的原始内容类型。
     *
     * <p>实现要点：容器（Tomcat）在提交响应头时，只要响应上残留字符集（{@code server.servlet.encoding.force=true}
     * 会由 CharacterEncodingFilter 预置 UTF-8），就会在 Content-Type 后追加 {@code ;charset=xxx}；
     * 这会让 {@code image/png} 之类的二进制类型不再是原始值。因此这里先清掉响应字符集，
     * 再把数据库中保存的原始字符串原样写入响应头（不做 MediaType 解析后的重写，避免大小写/参数被规范化）。</p>
     */
    @GetMapping("/download/{attachmentId}")
    public ResponseEntity<Resource> download(@PathVariable("attachmentId") Long attachmentId,
                                             HttpServletResponse response) {
        WikiAttachmentDownloadDTO download = attachmentService.download(attachmentId);

        String rawContentType = resolveRawContentType(download.getContentType());

        // 清掉过滤器预置的字符集，避免容器在写响应头时追加 ;charset=...
        response.setCharacterEncoding(null);
        // 直接写原始头，不经过会补 charset 的转换器
        response.setContentType(rawContentType);

        ResponseEntity.BodyBuilder builder = ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_TYPE, rawContentType)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(download.getFileName(), StandardCharsets.UTF_8)
                        .build()
                        .toString());
        if (download.getFileSize() != null && download.getFileSize() >= 0) {
            builder.contentLength(download.getFileSize());
        }
        return builder.body(new InputStreamResource(download.getStream()));
    }

    /**
     * 取上传时保存的原始 content_type；为空或非法时回落为二进制流。
     *
     * <p>解析只用于合法性校验，返回值始终是原始字符串本身，避免大小写或参数顺序被改写。</p>
     */
    private static String resolveRawContentType(String storedContentType) {
        if (storedContentType != null && !storedContentType.isBlank()) {
            try {
                MediaType.parseMediaType(storedContentType);
                return storedContentType;
            } catch (IllegalArgumentException ignored) {
                // 非法 content_type 回落为二进制流
            }
        }
        return MediaType.APPLICATION_OCTET_STREAM_VALUE;
    }

    /**
     * 删除附件：逻辑删除元数据并删除磁盘文件
     */
    @PreAuthorize("@permissionChecker.has('wiki:attachment:remove')")
    @DeleteMapping("/{attachmentId}")
    public R<Void> remove(@PathVariable("attachmentId") Long attachmentId) {
        attachmentService.deleteAttachment(attachmentId);
        return R.ok();
    }
}
