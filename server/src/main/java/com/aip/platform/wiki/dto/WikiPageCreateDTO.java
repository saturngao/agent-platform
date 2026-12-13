package com.aip.platform.wiki.dto;

import lombok.Data;

/**
 * 创建页面入参
 */
@Data
public class WikiPageCreateDTO {

    /** 所属空间ID */
    private Long spaceId;

    /** 父页面ID，根页面为 0 */
    private Long parentId;

    /** 页面标题 */
    private String title;

    /** 文档类型 PRD / PLAN / MEETING / CODE */
    private String docType;

    /** Markdown 正文原文 */
    private String content;

    /** 同级排序值 */
    private Integer sortOrder;
}
