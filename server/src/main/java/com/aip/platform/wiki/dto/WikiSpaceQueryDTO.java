package com.aip.platform.wiki.dto;

import lombok.Data;

/**
 * 空间查询条件（分页参数由 PageQuery 承载）
 */
@Data
public class WikiSpaceQueryDTO {

    /** 空间标识关键字 */
    private String spaceCode;

    /** 空间名称关键字 */
    private String spaceName;

    /** 状态 0 正常 / 1 停用 */
    private Integer status;
}
