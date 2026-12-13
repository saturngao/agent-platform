package com.aip.platform.wiki.config;

import com.aip.platform.wiki.support.DocTypeGuard;
import com.aip.platform.wiki.support.PageOrderApplier;
import com.aip.platform.wiki.support.PageTreeValidator;
import com.aip.platform.wiki.support.WikiPageQueryFilter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 知识文档纯逻辑组件装配
 *
 * <p>{@code com.aip.platform.wiki.support} 下的页面树约束、排序、文档类型守卫与组合过滤组件
 * 刻意保持无 Spring 注解（可直接 {@code new}，便于 JUnit 5 单测），因此在这里统一以
 * {@code @Bean} 暴露给容器，供 {@code WikiPageServiceImpl} / {@code WikiSpaceServiceImpl}
 * 的构造器注入使用。</p>
 *
 * <p>四个组件均无可变实例状态，按默认单例注册即可；此处只做装配，不改变任何行为逻辑。</p>
 */
@Configuration
public class WikiSupportConfig {

    /**
     * 页面树约束纯逻辑组件
     */
    @Bean
    public PageTreeValidator pageTreeValidator() {
        return new PageTreeValidator();
    }

    /**
     * 同级页面排序纯逻辑组件
     */
    @Bean
    public PageOrderApplier pageOrderApplier() {
        return new PageOrderApplier();
    }

    /**
     * 文档类型校验与 AST 页面只读守卫纯逻辑组件
     */
    @Bean
    public DocTypeGuard docTypeGuard() {
        return new DocTypeGuard();
    }

    /**
     * 页面组合过滤纯逻辑组件
     */
    @Bean
    public WikiPageQueryFilter wikiPageQueryFilter() {
        return new WikiPageQueryFilter();
    }
}
