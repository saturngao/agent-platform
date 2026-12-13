package com.aip.platform.wiki.dto;

import lombok.Data;

/**
 * 创建空间入参
 */
@Data
public class WikiSpaceCreateDTO {

    /** 空间标识 */
    private String spaceCode;

    /** 空间名称 */
    private String spaceName;

    /** 空间类型 PROJECT / CODE */
    private String spaceType;

    /** 空间说明 */
    private String description;
}
