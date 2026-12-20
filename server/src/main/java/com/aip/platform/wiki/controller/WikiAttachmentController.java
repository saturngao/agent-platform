package com.aip.platform.wiki.controller;

import com.aip.platform.common.BusinessException;
import com.aip.platform.common.R;
import com.aip.platform.wiki.entity.WikiAttachment;
import com.aip.platform.wiki.service.IWikiAttachmentService;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.UrlResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.MediaTypeFactory;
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

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;

/**
 * Wiki 页面附件接口
 *
 * <p>上传/下载走登录态；上传校验单文件 60MB、单次请求合计 120MB；
 * 下载按附件 ID 查库取存储路径（不信任用户输入路径）；
 * 内嵌图片经 /view/{id} 以登录态加载（不做静态映射，防 PRIVATE 空间泄露）；
 * 上传需 {@code wiki:attach:edit} 权限，删除需 {@code wiki:attach:remove} 权限。</p>
 */
@RestController
@RequestMapping("/api/wiki/attachment")
@RequiredArgsConstructor
public class WikiAttachmentController {

    private final IWikiAttachmentService attachmentService;

    /**
     * 页面附件列表（元数据 + 上传人名）
     */
    @GetMapping({"", "/list"})
    public R<List<WikiAttachment>> list(@RequestParam("pageId") Long pageId) {
        return R.ok(attachmentService.selectByPage(pageId));
    }

    /**
     * 上传附件（multipart：spaceId + pageId + usage + files，可多选）
     */
    @PreAuthorize("@permissionChecker.has('wiki:attach:edit')")
    @PostMapping({"/upload", ""})
    public R<List<WikiAttachment>> upload(@RequestParam("spaceId") Long spaceId,
                                          @RequestParam("pageId") Long pageId,
                                          @RequestParam(value = "usage", required = false,
                                                  defaultValue = "FILE") String usage,
                                          @RequestParam("files") List<MultipartFile> files) {
        List<WikiAttachment> saved = attachmentService.upload(spaceId, pageId, usage, files);
        // 回填 viewUrl 供编辑器写回图片 src
        saved.forEach(a -> a.setUploaderName(null));
        return R.ok("上传成功", saved);
    }

    /**
     * 下载附件（Content-Disposition 保留原始文件名）
     */
    @GetMapping("/download/{attachmentId}")
    public ResponseEntity<UrlResource> download(@PathVariable("attachmentId") Long attachmentId) {
        WikiAttachment meta = attachmentService.requireAttachment(attachmentId);
        Path file = attachmentService.resolveFile(meta);
        try {
            UrlResource resource = new UrlResource(file.toUri());
            String encodedName = URLEncoder.encode(
                    meta.getFileName() == null ? "attachment" : meta.getFileName(),
                    StandardCharsets.UTF_8).replace("+", "%20");
            return ResponseEntity.ok()
                    .header(HttpHeaders.CONTENT_DISPOSITION,
                            "attachment; filename*=UTF-8''" + encodedName)
                    .contentType(MediaType.APPLICATION_OCTET_STREAM)
                    .contentLength(meta.getFileSize() == null ? file.toFile().length() : meta.getFileSize())
                    .body(resource);
        } catch (Exception e) {
            throw new BusinessException("附件读取失败：" + e.getMessage());
        }
    }

    /**
     * 查看附件（内嵌图片 src 指向此接口；登录态 + requireRead 判定）
     */
    @GetMapping("/view/{attachmentId}")
    public ResponseEntity<UrlResource> view(@PathVariable("attachmentId") Long attachmentId) {
        WikiAttachment meta = attachmentService.requireAttachment(attachmentId);
        Path file = attachmentService.resolveFile(meta);
        try {
            UrlResource resource = new UrlResource(file.toUri());
            MediaType mediaType = MediaTypeFactory.getMediaType(meta.getFileName())
                    .orElse(MediaType.APPLICATION_OCTET_STREAM);
            return ResponseEntity.ok()
                    .contentType(mediaType)
                    .contentLength(meta.getFileSize() == null ? file.toFile().length() : meta.getFileSize())
                    .body(resource);
        } catch (Exception e) {
            throw new BusinessException("附件读取失败：" + e.getMessage());
        }
    }

    /**
     * 删除附件（逻辑删除，需 wiki:attach:remove 权限）
     */
    @PreAuthorize("@permissionChecker.has('wiki:attach:remove')")
    @DeleteMapping({"/{attachmentId}", "/remove/{attachmentId}"})
    public R<Void> remove(@PathVariable("attachmentId") Long attachmentId) {
        attachmentService.removeAttachment(attachmentId);
        return R.ok();
    }
}
