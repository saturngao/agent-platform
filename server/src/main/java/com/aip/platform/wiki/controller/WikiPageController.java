package com.aip.platform.wiki.controller;

import com.aip.platform.common.PageQuery;
import com.aip.platform.common.PageResult;
import com.aip.platform.common.R;
import com.aip.platform.wiki.dto.WikiPageCreateDTO;
import com.aip.platform.wiki.dto.WikiPageMoveDTO;
import com.aip.platform.wiki.dto.WikiPageOrderDTO;
import com.aip.platform.wiki.dto.WikiPageQueryDTO;
import com.aip.platform.wiki.dto.WikiPageUpdateDTO;
import com.aip.platform.wiki.entity.WikiPage;
import com.aip.platform.wiki.service.IWikiPageService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 知识文档-页面接口
 */
@RestController
@RequestMapping("/api/wiki/page")
@RequiredArgsConstructor
public class WikiPageController {

    private final IWikiPageService pageService;

    /**
     * 页面列表（分页，组合过滤）
     */
    @GetMapping("/list")
    public R<PageResult<WikiPage>> list(WikiPageQueryDTO params, PageQuery query) {
        return R.ok(pageService.selectPage(query, params));
    }

    /**
     * 空间内的扁平页面列表（前端据此构建页面树）
     */
    @GetMapping("/tree")
    public R<List<WikiPage>> tree(@RequestParam("spaceId") Long spaceId) {
        return R.ok(pageService.listTree(spaceId));
    }

    /**
     * 页面详情
     */
    @GetMapping("/{pageId}")
    public R<WikiPage> detail(@PathVariable("pageId") Long pageId) {
        return R.ok(pageService.getPage(pageId));
    }

    @PreAuthorize("@permissionChecker.has('wiki:doc:add')")
    @PostMapping
    public R<Long> add(@RequestBody WikiPageCreateDTO dto) {
        return R.ok(pageService.createPage(dto));
    }

    @PreAuthorize("@permissionChecker.has('wiki:doc:edit')")
    @PutMapping
    public R<Void> edit(@RequestBody WikiPageUpdateDTO dto) {
        pageService.updatePage(dto);
        return R.ok();
    }

    @PreAuthorize("@permissionChecker.has('wiki:doc:edit')")
    @PutMapping("/move")
    public R<Void> move(@RequestBody WikiPageMoveDTO dto) {
        pageService.movePage(dto);
        return R.ok();
    }

    @PreAuthorize("@permissionChecker.has('wiki:doc:edit')")
    @PutMapping("/order")
    public R<Void> order(@RequestBody WikiPageOrderDTO dto) {
        pageService.orderPages(dto);
        return R.ok();
    }

    @PreAuthorize("@permissionChecker.has('wiki:doc:remove')")
    @DeleteMapping("/{pageId}")
    public R<Void> remove(@PathVariable("pageId") Long pageId) {
        pageService.deletePage(pageId);
        return R.ok();
    }
}
