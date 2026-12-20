package com.aip.platform.wiki.sanitize;

import org.owasp.html.HtmlPolicyBuilder;
import org.owasp.html.PolicyFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Wiki HTML 净化策略配置（design D3）
 *
 * <p>白名单覆盖 wangEditor 5 会产出的结构标签；{@code style} 属性不放行
 * （expression()/url(javascript:) 风险，第一期不需要自定义样式）；
 * 协议白名单 http/https + 站内相对路径（内嵌图片为 {@code /api/wiki/attachment/...}）。
 * {@code PolicyFactory} 构建有成本，作为单例 Bean 只建一次。</p>
 */
@Configuration
public class WikiSanitizerConfig {

    @Bean
    public PolicyFactory wikiHtmlPolicyFactory() {
        return WikiHtmlSanitizer.buildPolicy();
    }

    /**
     * 供单测直接构建同一份策略（与 Bean 保持一致）
     */
    static PolicyFactory buildPolicyForTest() {
        return WikiHtmlSanitizer.buildPolicy();
    }
}
