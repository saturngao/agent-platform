package com.aip.platform.jira.collab;

import com.aip.platform.common.BusinessException;
import com.aip.platform.jira.file.JiraAttachmentStore;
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
 * 附件存储路径安全单元测试（任务 5.7：uuid 白名单、穿越样例被拒）
 */
class JiraAttachmentStoreTest {

    @TempDir
    Path tempDir;

    private static final Pattern STORE_NAME = Pattern.compile("^[0-9a-f]{32}\\.[a-z0-9]{1,10}$");

    @Test
    void traversalFileNameNeverEscapesIssueDir() {
        JiraAttachmentStore store = new JiraAttachmentStore(tempDir.toString());
        String storePath = store.save(1L, 101L, "../../etc/passwd",
                new ByteArrayInputStream("evil".getBytes()));
        // 存储路径只能是 jira/{projectId}/{issueId}/{uuid}.{ext}，不含任何用户输入片段
        assertTrue(storePath.matches("^jira/1/101/[0-9a-f]{32}\\.[a-z0-9]{1,10}$"),
                "存储路径应为服务端生成：" + storePath);
        assertTrue(Files.exists(tempDir.resolve(storePath)));
        // 原路径不落盘：tempDir 下不存在 etc 目录
        assertTrue(!Files.exists(tempDir.resolve("etc")), "穿越路径不应落盘");
    }

    @Test
    void storeNameIsUuidWithWhitelistedExt() {
        JiraAttachmentStore store = new JiraAttachmentStore(tempDir.toString());
        String a = store.storeName("设计稿.png");
        String b = store.storeName("设计稿.png");
        assertTrue(STORE_NAME.matcher(a).matches(), "存储名应为 uuid.ext：" + a);
        assertTrue(a.endsWith(".png"));
        assertNotEquals(a, b, "同名文件不得复用存储名");

        // 扩展名白名单清洗
        assertEquals("bin", JiraAttachmentStore.safeExt("noext"));
        assertEquals("bin", JiraAttachmentStore.safeExt(null));
        assertEquals("bin", JiraAttachmentStore.safeExt("a."));
        assertEquals("gz", JiraAttachmentStore.safeExt("archive.tar.gz"));
        // 非法字符全部剔除，仅剩字母数字
        assertEquals("etcpasswd", JiraAttachmentStore.safeExt("../../etc/passwd"));
    }

    @Test
    void resolveRejectsTraversalSamples() {
        JiraAttachmentStore store = new JiraAttachmentStore(tempDir.toString());
        // 正常路径可解析
        store.save(1L, 101L, "a.txt", new ByteArrayInputStream("x".getBytes()));
        assertTrue(Files.exists(store.resolve("jira/1/101/whatever.txt").getParent()));

        // 穿越样例一律拒绝
        assertThrows(BusinessException.class, () -> store.resolve("../../etc/passwd"));
        assertThrows(BusinessException.class, () -> store.resolve("../.."));
        assertThrows(BusinessException.class, () -> store.resolve("jira/../../secret"));
        assertThrows(BusinessException.class, () -> store.resolve(""));
        assertThrows(BusinessException.class, () -> store.resolve(null));
    }
}
