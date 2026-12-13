package com.aip.platform.wiki.dto;

import lombok.Data;

/**
 * 更新空间入参
 *
 * <p>spaceCode 可选：传入且与现值不同时会校验有效空间内的唯一性。</p>
 */
@Data
public class WikiSpaceUpdateDTO {

    private Long spaceId;

    private String spaceCode;

    private String spaceName;

    private String spaceType;

    private String description;

    /** 状态 0 正常 / 1 停用 */
    private Integer status;
}
