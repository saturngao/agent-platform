package com.aip.platform.knowledge.search;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class KeywordTokenizerTest {

    private final KeywordTokenizer tokenizer = new KeywordTokenizer();

    @Test
    void returnsEmptyForNullOrBlankText() {
        assertTrue(tokenizer.tokenize(null).isEmpty());
        assertTrue(tokenizer.tokenize("   ").isEmpty());
    }

    @Test
    void tokenizesEnglishWordsCaseInsensitivelyAndDeduplicates() {
        List<String> terms = tokenizer.tokenize("Hello HELLO world_1 foo-bar");

        assertEquals("world_1", terms.get(0));
        assertTrue(terms.contains("hello"));
        assertTrue(terms.contains("foo-bar"));
        assertEquals(3, terms.size());
    }

    @Test
    void generatesChineseBigramsAndPrefersLongerTerms() {
        assertEquals(List.of("中文", "文信", "信息", "息处", "处理"), tokenizer.tokenize("中文信息处理"));
    }

    @Test
    void dropsStopwords() {
        assertEquals(List.of("hello"), tokenizer.tokenize("的 了 是 the and hello"));
    }

    @Test
    void capsTermCountAtTwentyFour() {
        String text = IntStream.range(0, 30)
                .mapToObj(i -> String.format("w%02d", i))
                .reduce((a, b) -> a + " " + b)
                .orElse("");

        List<String> terms = tokenizer.tokenize(text);

        assertEquals(24, terms.size());
        assertTrue(terms.contains("w00"));
        assertFalse(terms.contains("w29"));
    }
}
