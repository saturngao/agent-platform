package com.aip.platform.wiki.dto;

import lombok.Data;

/**
 * AST 清单导入结果
 *
 * <p>字段名与前端消费的 camelCase 结构一致，不得改动。</p>
 */
@Data
public class WikiAstImportResultDTO {

    /** 仓库标识 */
    private String repoId;

    /** 新建页面数 */
    private int pagesCreated;

    /** 更新页面数 */
    private int pagesUpdated;

    /** 写入（新建 + 更新）的代码块数 */
    private int blocksUpserted;

    /** 标记为失效的代码块数 */
    private int blocksStaled;

    public WikiAstImportResultDTO() {
    }

    public WikiAstImportResultDTO(String repoId, int pagesCreated, int pagesUpdated,
                                  int blocksUpserted, int blocksStaled) {
        this.repoId = repoId;
        this.pagesCreated = pagesCreated;
        this.pagesUpdated = pagesUpdated;
        this.blocksUpserted = blocksUpserted;
        this.blocksStaled = blocksStaled;
    }
}
