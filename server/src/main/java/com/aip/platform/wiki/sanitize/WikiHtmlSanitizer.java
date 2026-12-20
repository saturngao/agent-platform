package com.aip.platform.wiki.sanitize;

import org.owasp.html.HtmlSanitizer;
import org.owasp.html.HtmlStreamEventReceiver;
import org.owasp.html.PolicyFactory;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Wiki 富文本 HTML 白名单净化与纯文本派生（design D3/D4）
 *
 * <p>净化：写入时一次，读路径信任库内 HTML。标签白名单与属性约束见
 * {@link #buildPolicy()}；{@code a} 强制补 {@code rel="noopener noreferrer"}，
 * {@code img[src]} 允许 http/https 与站内相对路径（OWASP 默认放行无协议 URL，
 * 显式声明协议白名单即同时保留相对地址）。</p>
 *
 * <p>纯文本派生：不信任客户端提交的纯文本，由净化后 HTML 走同一份
 * {@link PolicyFactory}（包一个只收集 text 事件的接收器）派生；表格单元格
 * 之间补制表符分隔（本版本无 HtmlChangeTextGenerator，用同策略文本化实现）。</p>
 */
@Component
public class WikiHtmlSanitizer {

    private final PolicyFactory policy;

    public WikiHtmlSanitizer(PolicyFactory policy) {
        this.policy = policy;
    }

    /**
     * 白名单策略（wangEditor 产出集；style 不放行）
     */
    public static PolicyFactory buildPolicy() {
        return new org.owasp.html.HtmlPolicyBuilder()
                .allowElements("p", "h1", "h2", "h3", "h4", "h5", "h6",
                        "ul", "ol", "li", "blockquote", "pre", "hr", "br",
                        "table", "thead", "tbody", "tr", "td", "th",
                        "strong", "b", "em", "i", "u", "s", "code", "span", "div",
                        "a", "img")
                // 链接：href/target/rel，强制 rel="noopener noreferrer"
                .allowAttributes("href", "target")
                .onElements("a")
                .requireRelsOnLinks("noopener", "noreferrer")
                // 图片：src/alt/width/height
                .allowAttributes("src", "alt", "width", "height")
                .onElements("img")
                // 表格单元格合并
                .allowAttributes("colspan", "rowspan")
                .onElements("td", "th")
                // 代码块语言标识
                .allowAttributes("class")
                .onElements("code")
                // 协议白名单：http/https + 站内相对路径（默认允许无协议 URL）
                .allowUrlProtocols("http", "https")
                .toFactory();
    }

    /**
     * 净化 HTML（写入时调用）
     */
    public String sanitize(String dirtyHtml) {
        if (dirtyHtml == null || dirtyHtml.isBlank()) {
            return "";
        }
        return policy.sanitize(dirtyHtml);
    }

    /**
     * 从净化后 HTML 派生纯文本（content_text 列；搜索与下期检索用）
     *
     * <p>用同一份策略包一个只收集 text 事件的接收器：结构标签全部丢弃，
     * 文本节点按序拼接；块级/表格单元格之间补空白分隔，单元格之间用制表符。</p>
     */
    public String toPlainText(String sanitizedHtml) {
        if (sanitizedHtml == null || sanitizedHtml.isBlank()) {
            return "";
        }
        StringBuilder text = new StringBuilder(sanitizedHtml.length() / 2 + 16);
        HtmlStreamEventReceiver collector = new TextCollector(text);
        HtmlSanitizer.sanitize(sanitizedHtml, policy.apply(collector));
        return text.toString().trim();
    }

    /**
     * 只收集文本事件的接收器：块级标签边界补换行、单元格边界补制表符
     */
    static final class TextCollector implements HtmlStreamEventReceiver {

        private static final String BLOCK_BREAK = "\n";
        private static final String CELL_SEP = "\t";

        private static final java.util.Set<String> BLOCK_TAGS = java.util.Set.of(
                "p", "h1", "h2", "h3", "h4", "h5", "h6", "ul", "ol", "li",
                "blockquote", "pre", "table", "thead", "tbody", "tr", "div", "hr");

        private final StringBuilder out;

        TextCollector(StringBuilder out) {
            this.out = out;
        }

        @Override
        public void openDocument() {
        }

        @Override
        public void closeDocument() {
        }

        @Override
        public void openTag(String elementName, List<String> attribs) {
            if ("td".equals(elementName) || "th".equals(elementName)) {
                if (out.length() > 0 && out.charAt(out.length() - 1) != '\n'
                        && out.charAt(out.length() - 1) != '\t') {
                    out.append(CELL_SEP);
                }
            } else if (BLOCK_TAGS.contains(elementName) && out.length() > 0) {
                out.append(BLOCK_BREAK);
            }
        }

        @Override
        public void closeTag(String elementName) {
            if ("td".equals(elementName) || "th".equals(elementName)) {
                // 单元格结束即分隔（后一个单元格开头也会补，去重）
                if (out.length() == 0 || (out.charAt(out.length() - 1) != '\t'
                        && out.charAt(out.length() - 1) != '\n')) {
                    out.append(CELL_SEP);
                }
            } else if (BLOCK_TAGS.contains(elementName)) {
                if (out.length() == 0 || out.charAt(out.length() - 1) != '\n') {
                    out.append(BLOCK_BREAK);
                }
            }
        }

        @Override
        public void text(String s) {
            if (s != null && !s.isBlank()) {
                // 归一化文本内部换行为空格（纯文本按块级分行的语义由标签边界负责）
                String normalized = s.replaceAll("\\s+", " ");
                out.append(normalized);
            }
        }
    }
}
