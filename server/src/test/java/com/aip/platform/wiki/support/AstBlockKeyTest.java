package com.aip.platform.wiki.support;

import com.aip.platform.common.BusinessException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 块标识生成单测（不启动 Spring、不连库）。
 *
 * <p>契约：{@code <repo_id>:<rel_path>#<symbol>@<start_line>-<end_line>}；
 * symbol 为空白时用 {@code __file__} 占位；生成的标识不得超过 700 字符。</p>
 */
class AstBlockKeyTest {

    private final AstBlockKey blockKey = new AstBlockKey();

    /* ------------------------- 标识格式 ------------------------- */

    @Test
    void formatsRepoPathSymbolAndLineRange() {
        assertEquals("agent-platform:server/src/main/java/com/aip/platform/llm/client/LlmClient.java"
                        + "#LlmClient.chat@93-136",
                blockKey.of("agent-platform",
                        "server/src/main/java/com/aip/platform/llm/client/LlmClient.java",
                        "LlmClient.chat", 93, 136));
    }

    @Test
    void trimsSurroundingWhitespaceOfComponents() {
        assertEquals("repo:src/Main.java#Main@1-20",
                blockKey.of("  repo  ", "  src/Main.java  ", "  Main  ", 1, 20));
    }

    /* ------------------------- symbol 占位 ------------------------- */

    @Test
    void blankSymbolUsesFilePlaceholder() {
        assertEquals("repo:src/Main.java#__file__@1-20",
                blockKey.of("repo", "src/Main.java", "   ", 1, 20));
    }

    @Test
    void nullSymbolUsesFilePlaceholder() {
        assertEquals("repo:src/Main.java#__file__@1-20",
                blockKey.of("repo", "src/Main.java", null, 1, 20));
    }

    @Test
    void symbolOrPlaceholderNormalizesBlankToPlaceholder() {
        assertEquals(AstBlockKey.FILE_SYMBOL_PLACEHOLDER, blockKey.symbolOrPlaceholder(null));
        assertEquals(AstBlockKey.FILE_SYMBOL_PLACEHOLDER, blockKey.symbolOrPlaceholder("  "));
        assertEquals("LlmClient.chat", blockKey.symbolOrPlaceholder(" LlmClient.chat "));
    }

    /* ------------------------- 唯一性 ------------------------- */

    @Test
    void differentSymbolsInSameFileProduceDistinctKeys() {
        String path = "server/src/Main.java";

        String first = blockKey.of("repo", path, "Main", 1, 20);
        String second = blockKey.of("repo", path, "Main.run", 21, 40);
        String third = blockKey.of("repo", path, "Main.stop", 41, 60);

        assertEquals(3, java.util.Set.of(first, second, third).size());
    }

    @Test
    void differentLineRangesOfSameSymbolProduceDistinctKeys() {
        String path = "server/src/Main.java";

        String first = blockKey.of("repo", path, "Main", 1, 20);
        String second = blockKey.of("repo", path, "Main", 1, 21);

        assertTrue(!first.equals(second));
    }

    /* ------------------------- 长度上限 ------------------------- */

    @Test
    void acceptsKeyOfExactlyMaxLength() {
        String path = pathMakingKeyLength(AstBlockKey.MAX_LENGTH, "repo", "S", 1, 2);

        String key = blockKey.of("repo", path, "S", 1, 2);

        assertEquals(AstBlockKey.MAX_LENGTH, key.length());
    }

    @Test
    void rejectsKeyLongerThanMaxLength() {
        String path = pathMakingKeyLength(AstBlockKey.MAX_LENGTH + 1, "repo", "S", 1, 2);

        BusinessException e = assertThrows(BusinessException.class,
                () -> blockKey.of("repo", path, "S", 1, 2));

        assertTrue(e.getMessage().contains("700"), e.getMessage());
    }

    @Test
    void assertLengthRejectsOverlongKey() {
        String overlong = "x".repeat(AstBlockKey.MAX_LENGTH + 1);

        assertThrows(BusinessException.class, () -> blockKey.assertLength(overlong));
    }

    /* ------------------------- 必填组件 ------------------------- */

    @Test
    void rejectsMissingRepoId() {
        assertThrows(BusinessException.class, () -> blockKey.of(null, "src/Main.java", "Main", 1, 2));
        assertThrows(BusinessException.class, () -> blockKey.of("  ", "src/Main.java", "Main", 1, 2));
    }

    @Test
    void rejectsMissingRelPath() {
        assertThrows(BusinessException.class, () -> blockKey.of("repo", null, "Main", 1, 2));
        assertThrows(BusinessException.class, () -> blockKey.of("repo", "  ", "Main", 1, 2));
    }

    @Test
    void rejectsMissingLineRange() {
        assertThrows(BusinessException.class, () -> blockKey.of("repo", "src/Main.java", "Main", null, 2));
        assertThrows(BusinessException.class, () -> blockKey.of("repo", "src/Main.java", "Main", 1, null));
    }

    /**
     * 构造一个 relPath，使最终块标识长度恰为 targetLength。
     */
    private static String pathMakingKeyLength(int targetLength, String repoId, String symbol,
                                              int startLine, int endLine) {
        int fixed = repoId.length() + 1 + 1 + symbol.length() + 1
                + String.valueOf(startLine).length() + 1 + String.valueOf(endLine).length();
        int pathLength = targetLength - fixed;
        if (pathLength <= 0) {
            throw new IllegalArgumentException("目标长度过小");
        }
        return "p".repeat(pathLength);
    }
}
