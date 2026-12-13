package com.aip.platform.wiki.support;

import com.aip.platform.common.BusinessException;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.UUID;

/**
 * 附件文件读写纯组件
 *
 * <p>不依赖 Spring，根目录通过构造参数注入，便于用 {@code @TempDir} 单测。
 * 目录结构：{@code <root>/<space_id>/<page_id>/<uuid8>_<安全文件名>}，
 * 磁盘文件名加 uuid 前缀避免同名覆盖与路径穿越；原始文件名保存在数据库用于展示与下载。
 * 构造函数不会创建任何目录，只有 {@link #save} 才会落盘，保证校验失败时目录中无残留。</p>
 */
public class WikiAttachmentStore {

    /** 磁盘文件名最大长度 */
    private static final int MAX_NAME_LENGTH = 120;

    private final Path root;

    public WikiAttachmentStore(String rootDir) {
        String dir = rootDir == null || rootDir.isBlank() ? "./data/wiki" : rootDir.trim();
        this.root = Path.of(dir).toAbsolutePath().normalize();
    }

    public Path getRoot() {
        return root;
    }

    /**
     * 写入附件文件。
     *
     * @param spaceId          所属空间ID
     * @param pageId           所属页面ID
     * @param originalFileName 原始文件名（仅用于生成安全的磁盘文件名）
     * @param in               文件内容流（由调用方关闭）
     * @return 相对根目录的存储路径（入库用）
     */
    public String save(Long spaceId, Long pageId, String originalFileName, InputStream in) {
        Path dir = pageDir(spaceId, pageId);
        String storedName = UUID.randomUUID().toString().substring(0, 8) + "_" + safeFileName(originalFileName);
        Path target = dir.resolve(storedName).normalize();
        if (!target.startsWith(root)) {
            throw new BusinessException("非法的附件路径");
        }
        try {
            Files.createDirectories(dir);
            Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            deleteQuietly(target);
            throw new BusinessException("保存附件失败：" + e.getMessage());
        }
        return spaceId + "/" + pageId + "/" + storedName;
    }

    /**
     * 读取附件文件流；文件不存在时抛业务异常。
     */
    public InputStream read(String storedPath) {
        Path target = resolve(storedPath);
        if (!Files.isRegularFile(target)) {
            throw new BusinessException("附件文件不存在");
        }
        try {
            return Files.newInputStream(target);
        } catch (IOException e) {
            throw new BusinessException("读取附件失败：" + e.getMessage());
        }
    }

    /**
     * 附件文件是否存在于磁盘。
     */
    public boolean exists(String storedPath) {
        return Files.isRegularFile(resolve(storedPath));
    }

    /**
     * 删除磁盘文件；文件已不存在时静默完成（幂等）。
     *
     * @return 是否实际删除了文件
     */
    public boolean delete(String storedPath) {
        if (storedPath == null || storedPath.isBlank()) {
            return false;
        }
        try {
            return Files.deleteIfExists(resolve(storedPath));
        } catch (IOException e) {
            // 删除磁盘文件失败不应阻断元数据的逻辑删除
            return false;
        }
    }

    /**
     * 解析相对路径为绝对路径（带目录穿越防护）。
     */
    public Path resolve(String storedPath) {
        if (storedPath == null || storedPath.isBlank()) {
            throw new BusinessException("非法的附件路径");
        }
        Path resolved = root.resolve(storedPath.replace('\\', '/')).normalize();
        if (!resolved.startsWith(root)) {
            throw new BusinessException("非法的附件路径");
        }
        return resolved;
    }

    private Path pageDir(Long spaceId, Long pageId) {
        if (spaceId == null || spaceId < 0) {
            throw new BusinessException("空间ID不合法");
        }
        if (pageId == null || pageId < 0) {
            throw new BusinessException("页面ID不合法");
        }
        Path dir = root.resolve(String.valueOf(spaceId)).resolve(String.valueOf(pageId)).normalize();
        if (!dir.startsWith(root)) {
            throw new BusinessException("非法的附件路径");
        }
        return dir;
    }

    private void deleteQuietly(Path target) {
        try {
            Files.deleteIfExists(target);
        } catch (IOException ignored) {
            // 清理半成品失败不覆盖原始异常
        }
    }

    private String safeFileName(String originalFileName) {
        String name = originalFileName == null ? "unnamed" : originalFileName.trim();
        name = name.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_");
        if (name.isEmpty() || ".".equals(name) || "..".equals(name)) {
            name = "unnamed";
        }
        if (name.length() > MAX_NAME_LENGTH) {
            int dot = name.lastIndexOf('.');
            String extension = dot > 0 ? name.substring(dot) : "";
            name = name.substring(0, MAX_NAME_LENGTH - extension.length()) + extension;
        }
        return name;
    }
}
