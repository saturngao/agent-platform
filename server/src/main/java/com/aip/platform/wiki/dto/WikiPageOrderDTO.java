package com.aip.platform.wiki.dto;

import lombok.Data;

import java.util.List;

/**
 * 同级页面排序入参
 */
@Data
public class WikiPageOrderDTO {

    /** 父页面ID，根页面为 0 */
    private Long parentId;

    /** 该父页面下的有序页面ID */
    private List<Long> pageIds;
}
