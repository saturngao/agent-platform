package com.aip.platform.wiki.dto;

import lombok.Data;

/**
 * AST 代码块查询入参
 */
@Data
public class WikiAstBlockQueryDTO {

    /** 所属页面ID（必填） */
    private Long pageId;

    /** 状态过滤 ACTIVE / STALE（可选） */
    private String status;
}
