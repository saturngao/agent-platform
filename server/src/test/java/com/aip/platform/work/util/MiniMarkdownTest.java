package com.aip.platform.work.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MiniMarkdownTest {

    @Test
    void returnsEmptyForNullOrBlankInput() {
        assertEquals("", MiniMarkdown.toHtml(null));
        assertEquals("", MiniMarkdown.toHtml("   "));
    }

    @Test
    void rendersHeadingsListsAndQuotes() {
        String html = MiniMarkdown.toHtml("# 标题\n## 二级\n\n- 第一项\n- **粗体**\n\n1. 第一\n2. 第二\n\n> 引用");

        assertTrue(html.contains("<h1>标题</h1>"));
        assertTrue(html.contains("<h2>二级</h2>"));
        assertTrue(html.contains("<ul><li>第一项</li><li><strong>粗体</strong></li></ul>"));
        assertTrue(html.contains("<ol><li>第一</li><li>第二</li></ol>"));
        assertTrue(html.contains("<blockquote>引用</blockquote>"));
    }

    @Test
    void rendersInlineFormattingAndCodeBlocks() {
        String html = MiniMarkdown.toHtml("`code` 与 [链接](https://example.com) 与 **重点**\n\n"
                + "```java\nif (a < b) { return \"x\"; }\n```");

        assertTrue(html.contains("<p><code>code</code> 与 "
                + "<a href=\"https://example.com\" target=\"_blank\">链接</a> 与 <strong>重点</strong></p>"));
        assertTrue(html.contains("<pre><code class=\"language-java\">"
                + "if (a &lt; b) { return &quot;x&quot;; }</code></pre>"));
    }

    @Test
    void escapesHtmlBeforeGeneratingMarkup() {
        String html = MiniMarkdown.toHtml("<script>alert('x')</script>");

        assertTrue(html.contains("&lt;script&gt;alert(&#39;x&#39;)&lt;/script&gt;"));
        assertFalse(html.contains("<script>"));
    }
}
