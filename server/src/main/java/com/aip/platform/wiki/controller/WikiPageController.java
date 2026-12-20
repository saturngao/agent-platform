package com.aip.platform.wiki.controller;

import com.aip.platform.common.R;
import com.aip.platform.wiki.entity.WikiPage;
import com.aip.platform.wiki.service.IWikiPageService;
import com.aip.platform.wiki.vo.WikiPageVersionVO;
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
 * Wiki 页面接口
 *
 * <p>读接口经 {@code requireRead}、写接口经 {@code requireWrite} + 按钮权限。</p>
 */
@RestController
@RequestMapping("/api/wiki/page")
@RequiredArgsConstructor
public class WikiPageController {

    private final IWikiPageService pageService;

    /**
     * 创建页面（首次保存生成版本 1）
     */
    @PreAuthorize("@permissionChecker.has('wiki:page:add')")
    @PostMapping({"", "/create"})
    public R<WikiPage> create(@RequestBody WikiPage page) {
        return R.ok("创建成功", pageService.createPage(page));
    }

    /**
     * 保存页面（乐观锁 + 版本快照，同一事务）
     */
    @PreAuthorize("@permissionChecker.has('wiki:page:edit')")
    @PutMapping({"", "/update"})
    public R<WikiPage> update(@RequestBody WikiPage page) {
        return R.ok("保存成功", pageService.savePage(page));
    }

    /**
     * 页面详情（含 content 与最后编辑人）
     */
    @GetMapping("/{pageId}")
    public R<WikiPage> detail(@PathVariable("pageId") Long pageId) {
        return R.ok(pageService.selectDetail(pageId));
    }

    /**
     * 空间页面树（平铺列表，前端组树）
     */
    @GetMapping("/tree/{spaceId}")
    public R<List<WikiPage>> tree(@PathVariable("spaceId") Long spaceId) {
        return R.ok(pageService.selectTree(spaceId));
    }

    /**
     * 面包屑（沿 parent_id 回溯，含自身）
     */
    @GetMapping("/breadcrumb/{pageId}")
    public R<List<WikiPage>> breadcrumb(@PathVariable("pageId") Long pageId) {
        return R.ok(pageService.breadcrumb(pageId));
    }

    /**
     * 空间首页（首页 pageId，无根级页面时为 null）
     */
    @GetMapping("/home/{spaceId}")
    public R<IWikiPageService.WikiSpaceHome> home(@PathVariable("spaceId") Long spaceId) {
        return R.ok(pageService.home(spaceId));
    }

    /**
     * 移动页面（防环校验）
     */
    @PreAuthorize("@permissionChecker.has('wiki:page:edit')")
    @PutMapping("/move/{pageId}/{targetParentId}")
    public R<Void> move(@PathVariable("pageId") Long pageId,
                        @PathVariable("targetParentId") Long targetParentId) {
        pageService.movePage(pageId, targetParentId);
        return R.ok();
    }

    /**
     * 同级排序（页面 id 有序列表）
     */
    @PreAuthorize("@permissionChecker.has('wiki:page:edit')")
    @PutMapping("/sort")
    public R<Void> sort(@RequestBody SortRequest req) {
        pageService.sortPages(req.getSpaceId(), req.getParentId(), req.getOrderedPageIds());
        return R.ok();
    }

    /**
     * 搜索（关键词 + 可选空间限定；结果受可见性过滤）
     */
    @GetMapping("/search")
    public R<List<WikiPage>> search(@RequestParam("kw") String kw,
                                    @RequestParam(value = "spaceId", required = false) Long spaceId) {
        return R.ok(pageService.search(kw, spaceId));
    }

    /**
     * 版本历史列表（版本号降序）
     */
    @GetMapping("/versions/{pageId}")
    public R<List<WikiPageVersionVO>> versions(@PathVariable("pageId") Long pageId) {
        return R.ok(pageService.versions(pageId));
    }

    /**
     * 查看指定历史版本内容
     */
    @GetMapping("/version/{pageId}/{version}")
    public R<WikiPageVersionVO> version(@PathVariable("pageId") Long pageId,
                                        @PathVariable("version") Long version) {
        return R.ok(pageService.version(pageId, version));
    }

    /**
     * 删除页面（级联逻辑删除子树 + 版本记录）
     */
    @PreAuthorize("@permissionChecker.has('wiki:page:remove')")
    @DeleteMapping({"/{pageId}", "/remove/{pageId}"})
    public R<Void> remove(@PathVariable("pageId") Long pageId) {
        pageService.deletePage(pageId);
        return R.ok();
    }

    /** 排序请求体 */
    @lombok.Data
    public static class SortRequest {
        private Long spaceId;
        private Long parentId;
        private List<Long> orderedPageIds;
    }
}
