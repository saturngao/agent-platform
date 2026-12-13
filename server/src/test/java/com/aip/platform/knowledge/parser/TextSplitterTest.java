package com.aip.platform.knowledge.parser;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TextSplitterTest {

    private final TextSplitter splitter = new TextSplitter();

    @Test
    void returnsEmptyListForNullOrBlankText() {
        assertTrue(splitter.split(null, 10, 0).isEmpty());
        assertTrue(splitter.split("   ", 10, 0).isEmpty());
    }

    @Test
    void keepsTextInOneChunkWhenItFitsBoundary() {
        assertEquals(List.of("12345"), splitter.split("12345", 5, 0));
        assertEquals(List.of("abcdef"), splitter.split("abcdef", 0, 999));
    }

    @Test
    void hardCutsLongTextWithOverlap() {
        String text = "abcdefghij".repeat(2) + "abcde";

        List<String> chunks = splitter.split(text, 10, 2);

        assertEquals(List.of(
                text.substring(0, 10),
                text.substring(8, 18),
                text.substring(16),
                text.substring(text.length() - 2)
        ), chunks);
    }

    @Test
    void mergesSmallTrailingFragmentIntoPreviousChunk() {
        assertEquals(List.of("abc\nx"), splitter.split("abc\n\nx", 8, 0));
    }

    @Test
    void clampsExcessiveOverlapToHalfOfChunkSize() {
        List<String> chunks = splitter.split("abcdefghijkl", 5, 999);

        assertEquals("abcde", chunks.get(0));
        assertEquals("defgh", chunks.get(1));
        assertTrue(chunks.size() >= 2);
    }
}
