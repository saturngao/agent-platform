package com.aip.platform.wiki.dto;

import lombok.Data;

/**
 * 更新页面入参
 */
@Data
public class WikiPageUpdateDTO {

    private Long pageId;

    private String title;

    /** 文档类型 PRD / PLAN / MEETING / CODE */
    private String docType;

    /** Markdown 正文原文 */
    private String content;

    /** 父页面ID，根页面为 0 */
    private Long parentId;

    /** 同级排序值 */
    private Integer sortOrder;
}
