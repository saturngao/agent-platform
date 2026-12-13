package com.aip.platform.wiki.dto;

import lombok.Data;

/**
 * 页面查询条件（分页参数由 PageQuery 承载）
 */
@Data
public class WikiPageQueryDTO {

    /** 所属空间ID */
    private Long spaceId;

    /** 文档类型 PRD / PLAN / MEETING / CODE */
    private String docType;

    /** 来源类型 MANUAL / AST */
    private String sourceType;

    /** 页面标题关键字 */
    private String title;
}
