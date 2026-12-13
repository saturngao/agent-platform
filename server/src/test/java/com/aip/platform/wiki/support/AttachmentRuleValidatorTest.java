package com.aip.platform.wiki.support;

import com.aip.platform.common.BusinessException;
import com.aip.platform.wiki.entity.WikiAttachment;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 附件规则与附件落盘纯逻辑单测（不启动 Spring、不连库、不碰真实 ./data/wiki）。
 */
class AttachmentRuleValidatorTest {

    private static final String EXTENSIONS =
            "pdf,doc,docx,xls,xlsx,ppt,pptx,md,txt,csv,png,jpg,jpeg,zip";

    private final AttachmentRuleValidator validator =
            new AttachmentRuleValidator(AttachmentRuleValidator.parseSize("50MB"), EXTENSIONS);

    /* ------------------------- 大小上限 ------------------------- */

    @Test
    void rejectsFileExceedingMaxSize() {
        long max = AttachmentRuleValidator.parseSize("1KB");

        BusinessException e = assertThrows(BusinessException.class,
                () -> new AttachmentRuleValidator(max, EXTENSIONS).assertSizeAllowed(max + 1));

        assertTrue(e.getMessage().contains("超过"));
    }

    @Test
    void acceptsFileAtMaxSize() {
        long max = AttachmentRuleValidator.parseSize("1KB");

        assertDoesNotThrow(() -> new AttachmentRuleValidator(max, EXTENSIONS).assertSizeAllowed(max));
    }

    @Test
    void rejectsNegativeSize() {
        assertThrows(BusinessException.class, () -> validator.assertSizeAllowed(-1L));
    }

    /* ------------------------- 扩展名白名单 ------------------------- */

    @Test
    void rejectsExtensionNotInWhitelist() {
        BusinessException e = assertThrows(BusinessException.class,
                () -> validator.assertExtensionAllowed("payload.exe"));

        assertTrue(e.getMessage().contains("不支持的文件类型"));
    }

    @Test
    void rejectsFileWithoutExtension() {
        assertThrows(BusinessException.class, () -> validator.assertExtensionAllowed("README"));
    }

    @Test
    void acceptsWhitelistedExtensionCaseInsensitively() {
        assertDoesNotThrow(() -> validator.assertExtensionAllowed("需求文档.PDF"));
        assertDoesNotThrow(() -> validator.assertExtensionAllowed("notes.Md"));
    }

    @Test
    void normalizesConfiguredExtensions() {
        AttachmentRuleValidator custom = new AttachmentRuleValidator(1024L, " .PDF , ,TXT ");

        assertEquals(List.of("pdf", "txt"), custom.getAllowedExtensions().stream().sorted().toList());
        assertDoesNotThrow(() -> custom.assertExtensionAllowed("a.pdf"));
    }

    /* ------------------------- 同页同名 ------------------------- */

    @Test
    void rejectsDuplicateFileNameOnSamePage() {
        List<WikiAttachment> existing = List.of(attachment(1L, 100L, "方案.pdf", 0));

        BusinessException e = assertThrows(BusinessException.class,
                () -> validator.assertNoDuplicateName(existing, 100L, "方案.pdf", null));

        assertTrue(e.getMessage().contains("已存在同名附件"));
    }

    @Test
    void allowsSameFileNameOnAnotherPage() {
        List<WikiAttachment> existing = List.of(attachment(1L, 100L, "方案.pdf", 0));

        assertDoesNotThrow(() -> validator.assertNoDuplicateName(existing, 200L, "方案.pdf", null));
    }

    @Test
    void ignoresLogicallyDeletedAttachmentsWhenCheckingDuplicates() {
        List<WikiAttachment> existing = List.of(attachment(1L, 100L, "方案.pdf", 2));

        assertDoesNotThrow(() -> validator.assertNoDuplicateName(existing, 100L, "方案.pdf", null));
    }

    /* ------------------------- 文件名归一 ------------------------- */

    @Test
    void keepsOriginalFileNameButStripsDirectoryPart() {
        assertEquals("方案.pdf", validator.requireOriginalFileName("C:\\tmp\\方案.pdf"));
        assertEquals("方案.pdf", validator.requireOriginalFileName("  /var/tmp/方案.pdf "));
    }

    @Test
    void rejectsBlankOrDotOnlyFileName() {
        assertThrows(BusinessException.class, () -> validator.requireOriginalFileName(null));
        assertThrows(BusinessException.class, () -> validator.requireOriginalFileName("   "));
        assertThrows(BusinessException.class, () -> validator.requireOriginalFileName(".."));
    }

    /* ------------------------- 大小配置解析 ------------------------- */

    @Test
    void parsesHumanReadableSize() {
        assertEquals(1024L, AttachmentRuleValidator.parseSize("1024"));
        assertEquals(1024L, AttachmentRuleValidator.parseSize("1KB"));
        assertEquals(50L * 1024 * 1024, AttachmentRuleValidator.parseSize("50MB"));
        assertEquals(2L * 1024 * 1024 * 1024, AttachmentRuleValidator.parseSize("2 gb"));
    }

    @Test
    void rejectsIllegalSizeConfiguration() {
        assertThrows(BusinessException.class, () -> AttachmentRuleValidator.parseSize(null));
        assertThrows(BusinessException.class, () -> AttachmentRuleValidator.parseSize(""));
        assertThrows(BusinessException.class, () -> AttachmentRuleValidator.parseSize("50TB"));
        assertThrows(BusinessException.class, () -> AttachmentRuleValidator.parseSize("0MB"));
    }

    /* ------------------------- 落盘 / 删除 ------------------------- */

    @Test
    void savesUnderSpaceAndPageDirectory(@TempDir Path tmp) throws IOException {
        WikiAttachmentStore store = new WikiAttachmentStore(tmp.toString());

        String storedPath = store.save(10L, 100L, "方案.pdf", stream("hello"));

        assertTrue(storedPath.startsWith("10/100/"), storedPath);
        assertTrue(Files.exists(tmp.resolve(storedPath)));
        assertEquals("hello", readAll(store.read(storedPath)));
    }

    @Test
    void storedFileNameDoesNotCollideForSameOriginalName(@TempDir Path tmp) {
        WikiAttachmentStore store = new WikiAttachmentStore(tmp.toString());

        String first = store.save(10L, 100L, "方案.pdf", stream("a"));
        String second = store.save(10L, 100L, "方案.pdf", stream("b"));

        assertFalse(first.equals(second));
        assertEquals("a", readAll(store.read(first)));
        assertEquals("b", readAll(store.read(second)));
    }

    @Test
    void deleteRemovesDiskFile(@TempDir Path tmp) {
        WikiAttachmentStore store = new WikiAttachmentStore(tmp.toString());
        String storedPath = store.save(10L, 100L, "方案.pdf", stream("hello"));

        assertTrue(store.delete(storedPath));
        assertFalse(store.exists(storedPath));
    }

    @Test
    void deleteIsSilentWhenDiskFileIsMissing(@TempDir Path tmp) {
        WikiAttachmentStore store = new WikiAttachmentStore(tmp.toString());

        assertDoesNotThrow(() -> store.delete("10/100/missing.pdf"));
        assertFalse(store.delete("10/100/missing.pdf"));
        assertDoesNotThrow(() -> store.delete(null));
        assertDoesNotThrow(() -> store.delete("  "));
    }

    @Test
    void readThrowsWhenDiskFileIsMissing(@TempDir Path tmp) {
        WikiAttachmentStore store = new WikiAttachmentStore(tmp.toString());

        assertThrows(BusinessException.class, () -> store.read("10/100/missing.pdf"));
    }

    @Test
    void rejectsPathTraversal(@TempDir Path tmp) {
        WikiAttachmentStore store = new WikiAttachmentStore(tmp.toString());

        assertThrows(BusinessException.class, () -> store.resolve("../../etc/passwd"));
        assertThrows(BusinessException.class, () -> store.save(null, 100L, "a.pdf", stream("x")));
    }

    @Test
    void doesNotCreateDirectoriesUntilSave(@TempDir Path tmp) {
        WikiAttachmentStore store = new WikiAttachmentStore(tmp.resolve("wiki").toString());

        assertFalse(Files.exists(tmp.resolve("wiki")));
        store.save(10L, 100L, "方案.pdf", stream("hello"));
        assertTrue(Files.isDirectory(tmp.resolve("wiki/10/100")));
    }

    private static InputStream stream(String content) {
        return new ByteArrayInputStream(content.getBytes(StandardCharsets.UTF_8));
    }

    private static String readAll(InputStream in) {
        try (in) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static WikiAttachment attachment(Long attachmentId, Long pageId, String fileName, int delFlag) {
        WikiAttachment attachment = new WikiAttachment();
        attachment.setAttachmentId(attachmentId);
        attachment.setPageId(pageId);
        attachment.setSpaceId(10L);
        attachment.setFileName(fileName);
        attachment.setStoredPath("10/" + pageId + "/" + attachmentId + "_" + fileName);
        attachment.setDelFlag(delFlag);
        return attachment;
    }
}
