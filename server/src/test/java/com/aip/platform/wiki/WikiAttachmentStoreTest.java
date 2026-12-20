package com.aip.platform.wiki;

import com.aip.platform.common.BusinessException;
import com.aip.platform.wiki.file.WikiAttachmentStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Wiki 附件存储路径安全单元测试（任务 5.1：uuid 白名单、穿越样例被拒、
 * resolve("jira/../x") 被拒——Wiki 子树外一律拒绝）
 */
class WikiAttachmentStoreTest {

    @TempDir
    Path tempDir;

    private static final Pattern STORE_NAME = Pattern.compile("^[0-9a-f]{32}\\.[a-z0-9]{1,10}$");

    @Test
    void traversalFileNameNeverEscapesPageDir() {
        WikiAttachmentStore store = new WikiAttachmentStore(tempDir.toString());
        String storePath = store.save(1L, 101L, "../../etc/passwd",
                new ByteArrayInputStream("evil".getBytes()));
        // 存储路径只能是 wiki/{spaceId}/{pageId}/{uuid}.{ext}，不含任何用户输入片段
        assertTrue(storePath.matches("^wiki/1/101/[0-9a-f]{32}\\.[a-z0-9]{1,10}$"),
                "存储路径应为服务端生成：" + storePath);
        assertTrue(Files.exists(tempDir.resolve(storePath)));
        // 原路径不落盘：tempDir 下不存在 etc 目录
        assertTrue(!Files.exists(tempDir.resolve("etc")), "穿越路径不应落盘");
    }

    @Test
    void storeNameIsUuidWithWhitelistedExt() {
        WikiAttachmentStore store = new WikiAttachmentStore(tempDir.toString());
        String a = store.storeName("设计稿.png");
        String b = store.storeName("设计稿.png");
        assertTrue(STORE_NAME.matcher(a).matches(), "存储名应为 uuid.ext：" + a);
        assertTrue(a.endsWith(".png"));
        assertNotEquals(a, b, "同名文件不得复用存储名");

        assertEquals("bin", WikiAttachmentStore.safeExt("noext"));
        assertEquals("bin", WikiAttachmentStore.safeExt(null));
        assertEquals("bin", WikiAttachmentStore.safeExt("a."));
        assertEquals("gz", WikiAttachmentStore.safeExt("archive.tar.gz"));
        assertEquals("etcpasswd", WikiAttachmentStore.safeExt("../../etc/passwd"));
    }

    @Test
    void resolveRejectsTraversalSamples() {
        WikiAttachmentStore store = new WikiAttachmentStore(tempDir.toString());
        store.save(1L, 101L, "a.txt", new ByteArrayInputStream("x".getBytes()));

        // 正常路径可解析
        assertTrue(Files.exists(store.resolve("wiki/1/101/whatever.txt").getParent()));

        // 穿越样例一律拒绝
        assertThrows(BusinessException.class, () -> store.resolve("../../etc/passwd"));
        assertThrows(BusinessException.class, () -> store.resolve("../.."));
        assertThrows(BusinessException.class, () -> store.resolve("wiki/../../secret"));
        assertThrows(BusinessException.class, () -> store.resolve(""));
        assertThrows(BusinessException.class, () -> store.resolve(null));
    }

    @Test
    void resolveRejectsJiraSubtree() {
        WikiAttachmentStore store = new WikiAttachmentStore(tempDir.toString());
        // Wiki 附件必须落在 wiki/ 子树内：jira/ 前缀即便不出穿越也应被拒
        assertThrows(BusinessException.class, () -> store.resolve("jira/../x"),
                "jira 子树路径应被拒绝");
        assertThrows(BusinessException.class, () -> store.resolve("jira/1/101/a.txt"),
                "jira 子树路径应被拒绝");
    }
}
