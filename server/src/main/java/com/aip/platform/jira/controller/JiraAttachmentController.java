package com.aip.platform.jira.controller;

import com.aip.platform.common.BusinessException;
import com.aip.platform.common.R;
import com.aip.platform.jira.entity.JiraAttachment;
import com.aip.platform.jira.service.IJiraAttachmentService;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.UrlResource;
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

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;

/**
 * JIRA Issue 附件接口
 *
 * <p>上传/下载走登录态；上传校验单文件 60MB、单次请求合计 120MB；
 * 下载按附件 ID 查库取存储路径（不信任用户输入路径）；
 * 删除需 {@code jira:attachment:remove} 权限。</p>
 */
@RestController
@RequestMapping("/api/jira/attachment")
@RequiredArgsConstructor
public class JiraAttachmentController {

    private final IJiraAttachmentService attachmentService;

    /**
     * 附件列表（元数据 + 上传人名）
     */
    @GetMapping({"", "/list"})
    public R<List<JiraAttachment>> list(@RequestParam("issueId") Long issueId) {
        return R.ok(attachmentService.selectByIssue(issueId));
    }

    /**
     * 上传附件（multipart：issueId + files，可多选）
     */
    @PostMapping({"/upload", ""})
    public R<List<JiraAttachment>> upload(@RequestParam("issueId") Long issueId,
                                          @RequestParam("files") List<MultipartFile> files) {
        return R.ok("上传成功", attachmentService.upload(issueId, files));
    }

    /**
     * 下载附件（Content-Disposition 保留原始文件名）
     */
    @GetMapping("/download/{attachmentId}")
    public ResponseEntity<UrlResource> download(@PathVariable("attachmentId") Long attachmentId) {
        JiraAttachment meta = attachmentService.requireAttachment(attachmentId);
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
     * 删除附件（逻辑删除，需 jira:attachment:remove 权限）
     */
    @PreAuthorize("@permissionChecker.has('jira:attachment:remove')")
    @DeleteMapping({"/{attachmentId}", "/remove/{attachmentId}"})
    public R<Void> remove(@PathVariable("attachmentId") Long attachmentId) {
        attachmentService.removeAttachment(attachmentId);
        return R.ok();
    }
}
