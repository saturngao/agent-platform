package com.aip.platform.wiki.file;

import com.aip.platform.common.BusinessException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.UUID;
import java.util.Locale;

/**
 * Wiki 附件落盘管理（design D8，复刻 JiraAttachmentStore）
 *
 * <p>目录结构：{@code <root>/wiki/{spaceId}/{pageId}/{uuid}.{ext}}。
 * 存储名由服务端生成（uuid + 白名单扩展名），用户提交的文件名仅作元数据保留，
 * 从构造上杜绝目录穿越与重名覆盖；下载按附件 ID 查库取 store_path 再经
 * {@link #resolve(String)} 白名单校验，不信任任何用户输入的路径。</p>
 */
@Slf4j
@Component
public class WikiAttachmentStore {

    private final Path root;

    public WikiAttachmentStore(@Value("${platform.upload.path:./uploads}") String dir) {
        this.root = Path.of(dir).toAbsolutePath().normalize();
        try {
            Files.createDirectories(this.root);
        } catch (IOException e) {
            log.error("[Wiki] 创建附件存储目录失败：{}", this.root, e);
        }
    }

    public Path getRoot() {
        return root;
    }

    /** 页面附件目录（spaceId/pageId 均为 Long，无穿越可能） */
    public Path pageDir(Long spaceId, Long pageId) {
        Path dir = root.resolve("wiki").resolve(String.valueOf(spaceId))
                .resolve(String.valueOf(pageId));
        try {
            Files.createDirectories(dir);
        } catch (IOException e) {
            throw new BusinessException("创建附件目录失败：" + e.getMessage());
        }
        return dir;
    }

    /**
     * 保存上传文件（存储名 = 32 位 hex uuid + 白名单扩展名；文件名不参与路径构造，
     * {@code ../../etc/passwd} 一类输入只会落到 uuid 存储名上，永不按原路径落盘）
     *
     * @return 相对存储根目录的路径（入库用），形如 wiki/1/101/3f2a...c9.png
     */
    public String save(Long spaceId, Long pageId, String originalName, InputStream in) {
        String storeName = storeName(originalName);
        Path target = pageDir(spaceId, pageId).resolve(storeName);
        try (in) {
            Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new BusinessException("保存附件失败：" + e.getMessage());
        }
        return "wiki/" + spaceId + "/" + pageId + "/" + storeName;
    }

    /**
     * 依据原始文件名生成带扩展名的存储名（扩展名做白名单清洗，防 ../ 与特殊字符）
     */
    public String storeName(String originalName) {
        return UUID.randomUUID().toString().replace("-", "") + "." + safeExt(originalName);
    }

    /** 解析相对存储根的路径（目录穿越防护：必须落在 wiki/ 子树下） */
    public Path resolve(String relativePath) {
        if (relativePath == null || relativePath.isBlank()) {
            throw new BusinessException("非法的附件路径");
        }
        Path wikiRoot = root.resolve("wiki");
        Path p = root.resolve(relativePath).normalize();
        if (!p.startsWith(wikiRoot)) {
            throw new BusinessException("非法的附件路径");
        }
        return p;
    }

    /** 扩展名白名单：仅字母数字，最长 10 位，无扩展名或非法一律 bin */
    public static String safeExt(String name) {
        if (name == null) {
            return "bin";
        }
        int dot = name.lastIndexOf('.');
        if (dot < 0 || dot == name.length() - 1) {
            return "bin";
        }
        String ext = name.substring(dot + 1).replaceAll("[^A-Za-z0-9]", "");
        if (ext.isEmpty() || ext.length() > 10) {
            return "bin";
        }
        return ext.toLowerCase(Locale.ROOT);
    }
}
