package com.aip.platform.wiki.controller;

import com.aip.platform.common.PageQuery;
import com.aip.platform.common.PageResult;
import com.aip.platform.common.R;
import com.aip.platform.wiki.dto.WikiSpaceCreateDTO;
import com.aip.platform.wiki.dto.WikiSpaceQueryDTO;
import com.aip.platform.wiki.dto.WikiSpaceUpdateDTO;
import com.aip.platform.wiki.entity.WikiSpace;
import com.aip.platform.wiki.service.IWikiSpaceService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 知识文档-空间接口
 */
@RestController
@RequestMapping("/api/wiki/space")
@RequiredArgsConstructor
public class WikiSpaceController {

    private final IWikiSpaceService spaceService;

    /**
     * 空间列表（分页）
     */
    @GetMapping("/list")
    public R<PageResult<WikiSpace>> list(WikiSpaceQueryDTO params, PageQuery query) {
        return R.ok(spaceService.selectSpacePage(query, params));
    }

    /**
     * 空间详情
     */
    @GetMapping("/{spaceId}")
    public R<WikiSpace> detail(@PathVariable("spaceId") Long spaceId) {
        return R.ok(spaceService.getSpace(spaceId));
    }

    @PreAuthorize("@permissionChecker.has('wiki:space:add')")
    @PostMapping
    public R<Long> add(@RequestBody WikiSpaceCreateDTO dto) {
        return R.ok(spaceService.createSpace(dto));
    }

    @PreAuthorize("@permissionChecker.has('wiki:space:edit')")
    @PutMapping
    public R<Void> edit(@RequestBody WikiSpaceUpdateDTO dto) {
        spaceService.updateSpace(dto);
        return R.ok();
    }

    @PreAuthorize("@permissionChecker.has('wiki:space:remove')")
    @DeleteMapping("/{spaceId}")
    public R<Void> remove(@PathVariable("spaceId") Long spaceId) {
        spaceService.deleteSpace(spaceId);
        return R.ok();
    }
}
