package com.aip.platform.wiki.sanitize;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Wiki HTML 净化与纯文本派生单元测试（任务 2.2）
 *
 * <p>覆盖：script 移除、事件属性移除且 src 保留、表格/代码块/加粗/列表保留、
 * 相对路径 img[src] 保留、中文文本派生、表格单元格文本分隔。</p>
 */
class WikiHtmlSanitizerTest {

    static WikiHtmlSanitizer sanitizer;

    @BeforeAll
    static void setUp() {
        sanitizer = new WikiHtmlSanitizer(WikiHtmlSanitizer.buildPolicy());
    }

    @Test
    void scriptTagRemoved() {
        String dirty = "<p>正文</p><script>alert(1)</script>";
        String clean = sanitizer.sanitize(dirty);
        assertFalse(clean.toLowerCase().contains("script"), "script 应被移除：" + clean);
        assertFalse(clean.contains("alert(1)"), "脚本内容应被移除：" + clean);
        assertTrue(clean.contains("正文"));
    }

    @Test
    void eventAttributeRemovedButSrcKept() {
        String dirty = "<img src=\"/x.png\" onerror=\"alert(1)\">";
        String clean = sanitizer.sanitize(dirty);
        assertFalse(clean.toLowerCase().contains("onerror"), "onerror 应被移除：" + clean);
        assertTrue(clean.contains("/x.png"), "src 应保留：" + clean);
        assertTrue(clean.toLowerCase().contains("<img"), "img 标签应保留：" + clean);
    }

    @Test
    void structuralTagsPreserved() {
        String dirty = "<table><thead><tr><th>列A</th><th>列B</th></tr></thead>"
                + "<tbody><tr><td>1</td><td>2</td></tr></tbody></table>"
                + "<pre><code class=\"language-java\">int a = 1;</code></pre>"
                + "<p><strong>加粗</strong> <em>斜体</em></p>"
                + "<ul><li>项目一</li><li>项目二</li></ul>";
        String clean = sanitizer.sanitize(dirty);
        assertTrue(clean.contains("<table"), "表格应保留：" + clean);
        assertTrue(clean.contains("<thead") || clean.contains("<tbody"), "表头表体应保留：" + clean);
        assertTrue(clean.contains("<td"), "单元格应保留：" + clean);
        assertTrue(clean.contains("<th"), "表头单元格应保留：" + clean);
        assertTrue(clean.contains("<pre"), "代码块应保留：" + clean);
        assertTrue(clean.contains("<code"), "code 应保留：" + clean);
        assertTrue(clean.contains("language-java"), "code class 应保留：" + clean);
        assertTrue(clean.contains("<strong"), "加粗应保留：" + clean);
        assertTrue(clean.contains("<ul"), "列表应保留：" + clean);
        assertTrue(clean.contains("<li"), "列表项应保留：" + clean);
    }

    @Test
    void relativeImgSrcKept() {
        String dirty = "<p><img src=\"/api/wiki/attachment/view/123\" alt=\"截图\"></p>";
        String clean = sanitizer.sanitize(dirty);
        assertTrue(clean.contains("/api/wiki/attachment/view/123"),
                "站内相对路径 src 应保留：" + clean);
        assertTrue(clean.contains("截图"), "alt 应保留：" + clean);
    }

    @Test
    void javascriptUrlRejected() {
        String dirty = "<a href=\"javascript:alert(1)\">点我</a>";
        String clean = sanitizer.sanitize(dirty);
        assertFalse(clean.toLowerCase().contains("javascript:"), "js 协议应被拒绝：" + clean);
    }

    @Test
    void anchorGetsNoopenerNoreferrer() {
        String dirty = "<p><a href=\"https://example.com\">外链</a></p>";
        String clean = sanitizer.sanitize(dirty);
        assertTrue(clean.contains("rel=\"noreferrer noopener\"") || clean.contains("rel=\"noopener noreferrer\""),
                "a 标签应强制补 rel=noopener noreferrer（顺序不敏感）：" + clean);
    }

    @Test
    void styleAttributeRemoved() {
        String dirty = "<p style=\"color:red\">带样式</p>";
        String clean = sanitizer.sanitize(dirty);
        assertFalse(clean.contains("style="), "style 属性不放行：" + clean);
        assertTrue(clean.contains("带样式"));
    }

    @Test
    void chineseTextDerived() {
        String html = "<p>你好 <strong>世界</strong></p>";
        String sanitized = sanitizer.sanitize(html);
        String text = sanitizer.toPlainText(sanitized);
        assertEquals("你好 世界", text);
        assertFalse(text.contains("<"), "纯文本不应含标签：" + text);
    }

    @Test
    void plainTextIsServerDerivedNotClientValue() {
        // 即使客户端提交伪造纯文本，服务端只从净化后 HTML 派生（此处验证派生结果正确）
        String sanitized = sanitizer.sanitize("<p>部署流程第一步</p>");
        String text = sanitizer.toPlainText(sanitized);
        assertEquals("部署流程第一步", text);
    }

    @Test
    void tableCellsSeparatedInPlainText() {
        String html = "<table><tbody>"
                + "<tr><td>单元格A</td><td>单元格B</td></tr>"
                + "<tr><td>单元格C</td><td>单元格D</td></tr>"
                + "</tbody></table>";
        String sanitized = sanitizer.sanitize(html);
        String text = sanitizer.toPlainText(sanitized);
        // 单元格之间必须有分隔符：A 与 B 之间要么制表符要么换行
        assertTrue(text.contains("单元格A") && text.contains("单元格B"),
                "单元格文本应保留：" + text);
        int idxA = text.indexOf("单元格A");
        int idxB = text.indexOf("单元格B");
        assertTrue(idxB > idxA + "单元格A".length(),
                "单元格 B 应在 A 之后且中间有分隔：" + text);
        String between = text.substring(idxA + "单元格A".length(), idxB);
        assertTrue(!between.isEmpty(),
                "单元格之间应有分隔符（制表符或换行）：" + text.replace("\t", "\\t").replace("\n", "\\n"));
    }

    @Test
    void searchTableDoesNotHitTableOnlyPage() {
        // spec 场景：正文含表格但不含文字 "table"，搜索 "table" 不命中
        // —— 通过 content_text 不含标签名保证
        String html = "<table><tbody><tr><td>数据</td><td>值</td></tr></tbody></table>";
        String text = sanitizer.toPlainText(sanitizer.sanitize(html));
        assertFalse(text.toLowerCase().contains("table"),
                "纯文本不应含标签名 table：" + text);
        assertFalse(text.contains("<td"), "纯文本不应含标签：" + text);
    }

    @Test
    void blankInputHandled() {
        assertEquals("", sanitizer.sanitize(null));
        assertEquals("", sanitizer.sanitize("  "));
        assertEquals("", sanitizer.toPlainText(null));
        assertEquals("", sanitizer.toPlainText(""));
    }

    @Test
    void linkAndTableAndCodeCombined() {
        String dirty = "<h2>部署手册</h2><p>参见 <a href=\"/wiki/page/1\">概述</a></p>"
                + "<table><thead><tr><th colspan=\"2\">环境</th></tr></thead></table>";
        String clean = sanitizer.sanitize(dirty);
        assertTrue(clean.contains("<h2>部署手册</h2>"));
        assertTrue(clean.contains("colspan=\"2\""), "colspan 应保留：" + clean);
    }
}
