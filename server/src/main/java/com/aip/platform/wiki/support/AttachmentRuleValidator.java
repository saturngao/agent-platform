package com.aip.platform.wiki.support;

import com.aip.platform.common.BusinessException;
import com.aip.platform.wiki.entity.WikiAttachment;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 附件规则纯逻辑组件
 *
 * <p>可直接 {@code new}，不依赖 Spring、数据库或 Mapper：单文件大小上限、扩展名白名单
 * （大小写不敏感）、同页同名判定、原始文件名归一。全部校验都发生在落盘之前，
 * 校验失败时文件目录中不会产生任何文件或子目录。</p>
 */
public class AttachmentRuleValidator {

    private static final Pattern SIZE_PATTERN =
            Pattern.compile("^(\\d+)\\s*(B|KB|MB|GB)?$");

    private final long maxSizeBytes;

    private final Set<String> allowedExtensions;

    /**
     * @param maxSizeBytes       单文件大小上限（字节）
     * @param allowedExtensions  允许的扩展名，逗号分隔或集合均可；去空白、去前导点、转小写
     */
    public AttachmentRuleValidator(long maxSizeBytes, String allowedExtensions) {
        this(maxSizeBytes, allowedExtensions == null ? List.of() : List.of(allowedExtensions.split(",")));
    }

    public AttachmentRuleValidator(long maxSizeBytes, Collection<String> allowedExtensions) {
        if (maxSizeBytes <= 0) {
            throw new BusinessException("附件大小上限配置不合法");
        }
        this.maxSizeBytes = maxSizeBytes;
        this.allowedExtensions = normalizeExtensions(allowedExtensions);
    }

    public long getMaxSizeBytes() {
        return maxSizeBytes;
    }

    public Set<String> getAllowedExtensions() {
        return Set.copyOf(allowedExtensions);
    }

    /**
     * 解析大小配置，支持 {@code 50MB} / {@code 1024} / {@code 2 gb} 等写法。
     */
    public static long parseSize(String text) {
        String normalized = text == null ? "" : text.trim().toUpperCase(Locale.ROOT);
        Matcher matcher = SIZE_PATTERN.matcher(normalized);
        if (!matcher.matches()) {
            throw new BusinessException("附件大小上限配置不合法：" + text);
        }
        long value;
        try {
            value = Long.parseLong(matcher.group(1));
        } catch (NumberFormatException e) {
            throw new BusinessException("附件大小上限配置不合法：" + text);
        }
        String unit = matcher.group(2) == null ? "B" : matcher.group(2);
        long factor = switch (unit) {
            case "KB" -> 1024L;
            case "MB" -> 1024L * 1024L;
            case "GB" -> 1024L * 1024L * 1024L;
            default -> 1L;
        };
        long bytes;
        try {
            bytes = Math.multiplyExact(value, factor);
        } catch (ArithmeticException e) {
            throw new BusinessException("附件大小上限配置不合法：" + text);
        }
        if (bytes <= 0) {
            throw new BusinessException("附件大小上限配置不合法：" + text);
        }
        return bytes;
    }

    /**
     * 归一化原始文件名：去掉客户端可能带上的目录部分，保留原始文件名本身用于展示与下载。
     */
    public String requireOriginalFileName(String rawFileName) {
        String name = rawFileName == null ? "" : rawFileName.trim();
        int separator = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
        if (separator >= 0) {
            name = name.substring(separator + 1).trim();
        }
        if (name.isEmpty() || ".".equals(name) || "..".equals(name)) {
            throw new BusinessException("文件名不合法");
        }
        return name;
    }

    /**
     * 取扩展名（小写、不含点）；无扩展名返回空串。
     */
    public String extensionOf(String fileName) {
        String name = fileName == null ? "" : fileName.trim();
        int separator = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
        if (separator >= 0) {
            name = name.substring(separator + 1);
        }
        int dot = name.lastIndexOf('.');
        if (dot <= 0 || dot == name.length() - 1) {
            return "";
        }
        return name.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    /**
     * 校验单文件大小上限。
     */
    public void assertSizeAllowed(long sizeBytes) {
        if (sizeBytes < 0) {
            throw new BusinessException("文件大小不合法");
        }
        if (sizeBytes > maxSizeBytes) {
            throw new BusinessException("文件大小超过上限（" + readableMaxSize() + "）");
        }
    }

    /**
     * 校验扩展名白名单（大小写不敏感）。
     */
    public void assertExtensionAllowed(String fileName) {
        String extension = extensionOf(fileName);
        if (extension.isEmpty() || !allowedExtensions.contains(extension)) {
            throw new BusinessException("不支持的文件类型：" + fileName);
        }
    }

    /**
     * 上传前的全部规则校验：大小上限 + 扩展名白名单。
     */
    public void assertUploadAllowed(String fileName, long sizeBytes) {
        assertSizeAllowed(sizeBytes);
        assertExtensionAllowed(fileName);
    }

    /**
     * 校验同一页面下不存在同名有效附件。
     *
     * @param existing             候选附件（通常是该页面下的附件；组件内部再按 pageId 过滤）
     * @param pageId               目标页面
     * @param fileName             待上传的原始文件名
     * @param excludeAttachmentId  排除自身，可为 null
     */
    public void assertNoDuplicateName(List<WikiAttachment> existing, Long pageId, String fileName,
                                      Long excludeAttachmentId) {
        if (pageId == null) {
            throw new BusinessException("页面ID不能为空");
        }
        String normalized = fileName == null ? "" : fileName.trim();
        if (existing == null) {
            return;
        }
        for (WikiAttachment attachment : existing) {
            if (attachment == null || attachment.getAttachmentId() == null) {
                continue;
            }
            if (attachment.getDelFlag() != null && attachment.getDelFlag() == WikiConstants.DELETED) {
                continue;
            }
            if (!pageId.equals(attachment.getPageId())) {
                continue;
            }
            if (excludeAttachmentId != null && excludeAttachmentId.equals(attachment.getAttachmentId())) {
                continue;
            }
            String existingName = attachment.getFileName() == null ? "" : attachment.getFileName().trim();
            if (normalized.equals(existingName)) {
                throw new BusinessException("该页面已存在同名附件：" + normalized);
            }
        }
    }

    private String readableMaxSize() {
        long mb = maxSizeBytes / (1024L * 1024L);
        if (maxSizeBytes % (1024L * 1024L) == 0 && mb > 0) {
            return mb + "MB";
        }
        return maxSizeBytes + "B";
    }

    private static Set<String> normalizeExtensions(Collection<String> raw) {
        Set<String> normalized = new LinkedHashSet<>();
        if (raw == null) {
            return normalized;
        }
        for (String item : raw) {
            if (item == null) {
                continue;
            }
            String extension = item.trim();
            while (extension.startsWith(".")) {
                extension = extension.substring(1);
            }
            extension = extension.toLowerCase(Locale.ROOT);
            if (!extension.isEmpty()) {
                normalized.add(extension);
            }
        }
        return normalized;
    }
}
