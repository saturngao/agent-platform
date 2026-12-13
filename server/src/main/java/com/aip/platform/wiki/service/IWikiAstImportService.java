package com.aip.platform.wiki.service;

import com.aip.platform.wiki.dto.WikiAstBlockQueryDTO;
import com.aip.platform.wiki.dto.WikiAstImportDTO;
import com.aip.platform.wiki.dto.WikiAstImportResultDTO;
import com.aip.platform.wiki.entity.WikiAstBlock;

import java.util.List;

/**
 * AST 清单导入服务
 */
public interface IWikiAstImportService {

    /**
     * 导入 AST 清单：按源文件路径聚合生成或更新代码文档页面，幂等 upsert 代码块，
     * 并将本次清单未出现的既有有效代码块标记为失效（不物理删除）。
     *
     * <p>全流程在单事务内完成；字段缺失或命中排除路径时整批拒绝，不写入任何代码块与页面。</p>
     */
    WikiAstImportResultDTO importManifest(WikiAstImportDTO dto);

    /**
     * 查询页面下的代码块（状态可空）。
     */
    List<WikiAstBlock> listBlocks(WikiAstBlockQueryDTO query);
}
