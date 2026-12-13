package com.aip.platform.wiki.controller;

import com.aip.platform.common.R;
import com.aip.platform.wiki.dto.WikiAstBlockQueryDTO;
import com.aip.platform.wiki.dto.WikiAstImportDTO;
import com.aip.platform.wiki.dto.WikiAstImportResultDTO;
import com.aip.platform.wiki.entity.WikiAstBlock;
import com.aip.platform.wiki.service.IWikiAstImportService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 知识文档-AST 清单导入接口
 *
 * <p>路径、参数名与返回结构与前端契约一致，不得改动。</p>
 */
@RestController
@RequestMapping("/api/wiki/ast")
@RequiredArgsConstructor
public class WikiAstImportController {

    private final IWikiAstImportService astImportService;

    /**
     * 导入 AST 清单
     */
    @PreAuthorize("@permissionChecker.has('wiki:ast:generate')")
    @PostMapping("/import")
    public R<WikiAstImportResultDTO> importManifest(@RequestBody WikiAstImportDTO dto) {
        return R.ok(astImportService.importManifest(dto));
    }

    /**
     * 页面下的代码块列表（status 可空：ACTIVE / STALE）
     */
    @GetMapping("/block/list")
    public R<List<WikiAstBlock>> listBlocks(@RequestParam(value = "pageId", required = false) Long pageId,
                                            @RequestParam(value = "status", required = false) String status) {
        WikiAstBlockQueryDTO query = new WikiAstBlockQueryDTO();
        query.setPageId(pageId);
        query.setStatus(status);
        return R.ok(astImportService.listBlocks(query));
    }
}
