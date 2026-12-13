package com.aip.platform.wiki.dto;

import lombok.Data;

/**
 * 移动页面入参
 */
@Data
public class WikiPageMoveDTO {

    private Long pageId;

    /** 目标父页面ID，根页面为 0 */
    private Long parentId;
}
