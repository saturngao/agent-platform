package com.aip.platform.wiki.dto;

import lombok.Data;

import java.util.List;

/**
 * AST 清单导入入参
 *
 * <p>字段名与前端提交的 JSON（camelCase）一致，不得改动。</p>
 */
@Data
public class WikiAstImportDTO {

    /** 仓库标识 */
    private String repoId;

    /** 提交标识（可选，写入每个代码块） */
    private String commitId;

    /** 目标空间ID（可选；不传时在有效空间中查找唯一的 CODE 空间） */
    private Long spaceId;

    /** 清单项 */
    private List<WikiAstBlockItemDTO> blocks;
}
