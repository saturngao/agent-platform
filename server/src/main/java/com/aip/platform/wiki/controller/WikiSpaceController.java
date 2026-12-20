package com.aip.platform.wiki.controller;

import com.aip.platform.common.PageResult;
import com.aip.platform.common.R;
import com.aip.platform.wiki.entity.WikiSpace;
import com.aip.platform.wiki.entity.WikiSpaceMember;
import com.aip.platform.wiki.service.IWikiSpaceService;
import com.aip.platform.system.vo.PageParam;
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
 * Wiki 知识空间接口
 *
 * <p>REST 双映射兼容前端：{@code ""} 与 {@code /list}、{@code /add}、{@code /edit}、
 * {@code /remove/{ids}} 均可访问；风格与 {@code JiraProjectController} 一致。</p>
 */
@RestController
@RequestMapping("/api/wiki/space")
@RequiredArgsConstructor
public class WikiSpaceController {

    private final IWikiSpaceService spaceService;

    /**
     * 空间列表（分页；PUBLIC + 自己为成员的空间）
     */
    @GetMapping({"", "/list"})
    public R<PageResult<WikiSpace>> list(WikiSpace space, PageParam query) {
        return R.ok(spaceService.selectPage(query, space));
    }

    /**
     * 空间下拉（不分页）
     */
    @GetMapping("/all")
    public R<List<WikiSpace>> all(WikiSpace space) {
        return R.ok(spaceService.selectList(space));
    }

    /**
     * 按空间键查询（静态路由 /wiki/page/:spaceKey 用）
     */
    @GetMapping("/key/{spaceKey}")
    public R<WikiSpace> byKey(@PathVariable("spaceKey") String spaceKey) {
        return R.ok(spaceService.selectByKey(spaceKey));
    }

    /**
     * 空间详情（含成员数/页面数/关联 JIRA 项目信息）
     */
    @GetMapping("/{spaceId}")
    public R<WikiSpace> detail(@PathVariable("spaceId") Long spaceId) {
        return R.ok(spaceService.selectById(spaceId));
    }

    /**
     * 新增空间（键唯一校验，创建者自动 ADMIN）
     */
    @PreAuthorize("@permissionChecker.has('wiki:space:add')")
    @PostMapping({"", "/add"})
    public R<WikiSpace> add(@RequestBody WikiSpace space) {
        spaceService.insertSpace(space);
        return R.ok("新增成功", space);
    }

    /**
     * 修改空间（键不可修改；仅空间管理员）
     */
    @PreAuthorize("@permissionChecker.has('wiki:space:edit')")
    @PutMapping({"", "/edit"})
    public R<Void> edit(@RequestBody WikiSpace space) {
        spaceService.updateSpace(space);
        return R.ok();
    }

    /**
     * 批量删除空间（级联逻辑删除页面/版本/附件记录）
     */
    @PreAuthorize("@permissionChecker.has('wiki:space:remove')")
    @DeleteMapping({"/{ids}", "/remove/{ids}"})
    public R<Void> remove(@PathVariable("ids") List<Long> ids) {
        spaceService.deleteSpaces(ids);
        return R.ok();
    }

    // ==================== 成员管理 ====================

    /**
     * 空间成员列表
     */
    @GetMapping("/member/{spaceId}")
    public R<List<WikiSpaceMember>> members(@PathVariable("spaceId") Long spaceId) {
        return R.ok(spaceService.selectMembers(spaceId));
    }

    /**
     * 添加空间成员（仅空间 ADMIN）
     */
    @PreAuthorize("@permissionChecker.has('wiki:space:edit')")
    @PostMapping("/member")
    public R<Void> addMember(@RequestBody WikiSpaceMember member) {
        spaceService.insertMember(member);
        return R.ok();
    }

    /**
     * 更新成员角色（仅空间 ADMIN）
     */
    @PreAuthorize("@permissionChecker.has('wiki:space:edit')")
    @PutMapping("/member")
    public R<Void> editMember(@RequestBody WikiSpaceMember member) {
        spaceService.updateMember(member);
        return R.ok();
    }

    /**
     * 移除空间成员（仅空间 ADMIN）
     */
    @PreAuthorize("@permissionChecker.has('wiki:space:edit')")
    @DeleteMapping("/member/{memberId}")
    public R<Void> removeMember(@PathVariable("memberId") Long memberId) {
        spaceService.deleteMember(memberId);
        return R.ok();
    }

    // ==================== JIRA 侧只读入口 ====================

    /**
     * Issue 详情页"相关文档"入口：按 JIRA 项目 ID 查关联空间
     * （返回 null 表示未关联；非成员读 PRIVATE 时 canRead=false 由前端隐藏入口）
     */
    @GetMapping("/jira/{projectId}")
    public R<WikiSpace> findByJiraProject(@PathVariable("projectId") Long projectId,
                                          @RequestParam(value = "canRead", required = false,
                                                  defaultValue = "false") boolean canRead) {
        return R.ok(spaceService.findByJiraProject(projectId));
    }
}
