package com.aip.platform.wiki.support;

import com.aip.platform.common.BusinessException;
import com.aip.platform.wiki.dto.WikiAstBlockItemDTO;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * AST 清单校验单测（不启动 Spring、不连库）。
 *
 * <p>覆盖：字段完整性（整批拒绝）、排除路径（整批拒绝）、relPath 规范为无前导 {@code ./}
 * 的 POSIX 相对路径、块标识长度上限。</p>
 */
class AstManifestValidatorTest {

    private final AstManifestValidator validator = new AstManifestValidator();

    /* ------------------------- 路径规范化 ------------------------- */

    @Test
    void normalizesBackslashesToPosixSeparators() {
        assertEquals("server/src/main/Main.java",
                validator.normalizeRelPath("server\\src\\main\\Main.java"));
    }

    @Test
    void stripsLeadingDotSlash() {
        assertEquals("server/src/Main.java", validator.normalizeRelPath("./server/src/Main.java"));
        assertEquals("server/src/Main.java", validator.normalizeRelPath(".\\server\\src\\Main.java"));
        assertEquals("server/src/Main.java", validator.normalizeRelPath("././server/src/Main.java"));
    }

    @Test
    void collapsesDuplicateSeparators() {
        assertEquals("server/src/Main.java", validator.normalizeRelPath("server//src///Main.java"));
    }

    @Test
    void trimsSurroundingWhitespace() {
        assertEquals("server/src/Main.java", validator.normalizeRelPath("  server/src/Main.java  "));
    }

    @Test
    void keepsAlreadyNormalizedPathUnchanged() {
        assertEquals("server/src/Main.java", validator.normalizeRelPath("server/src/Main.java"));
    }

    /* ------------------------- 字段完整性（整批拒绝） ------------------------- */

    @Test
    void rejectsManifestWithMissingRelPath() {
        List<WikiAstBlockItemDTO> blocks = List.of(
                item("server/src/Main.java", "Main", 1, 20),
                item(null, "Other", 1, 20));

        BusinessException e = assertThrows(BusinessException.class,
                () -> validator.validate("repo", blocks));

        assertTrue(e.getMessage().contains("relPath"), e.getMessage());
    }

    @Test
    void rejectsManifestWithMissingSymbol() {
        List<WikiAstBlockItemDTO> blocks = List.of(item("server/src/Main.java", null, 1, 20));

        BusinessException e = assertThrows(BusinessException.class,
                () -> validator.validate("repo", blocks));

        assertTrue(e.getMessage().contains("symbol"), e.getMessage());
    }

    @Test
    void rejectsManifestWithMissingStartLine() {
        List<WikiAstBlockItemDTO> blocks = List.of(item("server/src/Main.java", "Main", null, 20));

        BusinessException e = assertThrows(BusinessException.class,
                () -> validator.validate("repo", blocks));

        assertTrue(e.getMessage().contains("startLine"), e.getMessage());
    }

    @Test
    void rejectsManifestWithMissingEndLine() {
        List<WikiAstBlockItemDTO> blocks = List.of(item("server/src/Main.java", "Main", 1, null));

        BusinessException e = assertThrows(BusinessException.class,
                () -> validator.validate("repo", blocks));

        assertTrue(e.getMessage().contains("endLine"), e.getMessage());
    }

    @Test
    void rejectsNullItemAsMissingAllRequiredFields() {
        List<WikiAstBlockItemDTO> blocks = new ArrayList<>();
        blocks.add(item("server/src/Main.java", "Main", 1, 20));
        blocks.add(null);

        BusinessException e = assertThrows(BusinessException.class,
                () -> validator.validate("repo", blocks));

        assertTrue(e.getMessage().contains("relPath"), e.getMessage());
        assertTrue(e.getMessage().contains("symbol"), e.getMessage());
        assertTrue(e.getMessage().contains("startLine"), e.getMessage());
        assertTrue(e.getMessage().contains("endLine"), e.getMessage());
    }

    @Test
    void blankSymbolIsNotTreatedAsMissing() {
        List<WikiAstBlockItemDTO> blocks = List.of(item("server/src/Main.java", "   ", 1, 20));

        List<WikiAstBlockItemDTO> normalized = assertDoesNotThrow(
                () -> validator.validate("repo", blocks));

        assertEquals(1, normalized.size());
        assertEquals("repo:server/src/Main.java#__file__@1-20",
                validator.blockKeyOf("repo", normalized.get(0)));
    }

    @Test
    void blankRelPathIsTreatedAsMissing() {
        List<WikiAstBlockItemDTO> blocks = List.of(item("   ", "Main", 1, 20));

        BusinessException e = assertThrows(BusinessException.class,
                () -> validator.validate("repo", blocks));

        assertTrue(e.getMessage().contains("relPath"), e.getMessage());
    }

    /* ------------------------- 排除路径（整批拒绝） ------------------------- */

    @Test
    void rejectsEveryExcludedPathSegment() {
        for (String excluded : AstManifestValidator.EXCLUDED_PATH_SEGMENTS) {
            List<WikiAstBlockItemDTO> blocks = List.of(
                    item("server/src/Main.java", "Main", 1, 20),
                    item("web/" + excluded + "/index.js", "run", 1, 5));

            BusinessException e = assertThrows(BusinessException.class,
                    () -> validator.validate("repo", blocks), "应拒绝排除路径段：" + excluded);

            assertTrue(e.getMessage().contains(excluded), e.getMessage());
            assertTrue(e.getMessage().contains("web/" + excluded + "/index.js"), e.getMessage());
        }
    }

    @Test
    void rejectsExcludedSegmentAfterPathNormalization() {
        List<WikiAstBlockItemDTO> blocks = List.of(item(".\\web\\node_modules\\pkg\\index.js", "run", 1, 5));

        BusinessException e = assertThrows(BusinessException.class,
                () -> validator.validate("repo", blocks));

        assertTrue(e.getMessage().contains("node_modules"), e.getMessage());
    }

    @Test
    void allowsPathThatOnlyContainsExcludedNameAsSubstring() {
        List<WikiAstBlockItemDTO> blocks = List.of(
                item("server/src/target-utils/Main.java", "Main", 1, 20),
                item("server/src/database/Schema.java", "Schema", 1, 20));

        assertDoesNotThrow(() -> validator.validate("repo", blocks));
    }

    /* ------------------------- 块标识长度 ------------------------- */

    @Test
    void rejectsManifestWhenGeneratedBlockKeyExceedsMaxLength() {
        String longPath = "p".repeat(AstBlockKey.MAX_LENGTH);
        List<WikiAstBlockItemDTO> blocks = List.of(item(longPath, "S", 1, 2));

        BusinessException e = assertThrows(BusinessException.class,
                () -> validator.validate("repo", blocks));

        assertTrue(e.getMessage().contains("700"), e.getMessage());
    }

    /* ------------------------- 清单整体 ------------------------- */

    @Test
    void rejectsMissingRepoId() {
        assertThrows(BusinessException.class,
                () -> validator.validate(null, List.of(item("server/src/Main.java", "Main", 1, 20))));
        assertThrows(BusinessException.class,
                () -> validator.validate("   ", List.of(item("server/src/Main.java", "Main", 1, 20))));
    }

    @Test
    void rejectsEmptyManifest() {
        assertThrows(BusinessException.class, () -> validator.validate("repo", null));
        assertThrows(BusinessException.class, () -> validator.validate("repo", List.of()));
    }

    @Test
    void validateReturnsNormalizedCopiesWithoutMutatingInput() {
        WikiAstBlockItemDTO raw = item(".\\server\\src\\Main.java", "  Main  ", 1, 20);
        List<WikiAstBlockItemDTO> blocks = List.of(raw);

        List<WikiAstBlockItemDTO> normalized = validator.validate("repo", blocks);

        assertEquals(".\\server\\src\\Main.java", raw.getRelPath());
        assertEquals("  Main  ", raw.getSymbol());
        assertEquals("server/src/Main.java", normalized.get(0).getRelPath());
        assertEquals("Main", normalized.get(0).getSymbol());
        assertEquals("java", normalized.get(0).getLang());
        assertEquals("public class Main {}", normalized.get(0).getContent());
    }

    @Test
    void blockKeyOfUsesNormalizedRelPathAndPlaceholder() {
        List<WikiAstBlockItemDTO> normalized = validator.validate("repo",
                List.of(item("./server/src/Main.java", "Main", 1, 20)));

        assertEquals("repo:server/src/Main.java#Main@1-20",
                validator.blockKeyOf("repo", normalized.get(0)));
    }

    private static WikiAstBlockItemDTO item(String relPath, String symbol, Integer startLine, Integer endLine) {
        WikiAstBlockItemDTO item = new WikiAstBlockItemDTO();
        item.setRelPath(relPath);
        item.setLang("java");
        item.setModule("server");
        item.setSymbol(symbol);
        item.setSymbolKind("class");
        item.setStartLine(startLine);
        item.setEndLine(endLine);
        item.setContent("public class Main {}");
        return item;
    }
}
