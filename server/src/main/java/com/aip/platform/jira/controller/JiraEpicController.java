package com.aip.platform.jira.controller;

import com.aip.platform.common.R;
import com.aip.platform.jira.board.JiraBoardService;
import com.aip.platform.jira.entity.JiraEpic;
import com.aip.platform.jira.service.IJiraEpicService;
import com.aip.platform.jira.vo.JiraEpicStatVO;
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
 * JIRA Epic 接口（面板统计 + 维护入口，验收缺口 G4）
 *
 * <p>REST 双映射兼容前端：{@code ""} 与 {@code /list}、{@code /add}、{@code /edit}、
 * {@code /remove/{ids}} 均可访问。</p>
 */
@RestController
@RequestMapping("/api/jira/epic")
@RequiredArgsConstructor
public class JiraEpicController {

    private final JiraBoardService boardService;
    private final IJiraEpicService epicService;

    /**
     * Epic 分组统计：每组 Issue 数 / 完成数 / 完成度%；未挂 Epic 的归入"无 Epic"
     */
    @GetMapping("/stat")
    public R<List<JiraEpicStatVO>> stat(@RequestParam("projectId") Long projectId) {
        return R.ok(boardService.epicStat(projectId));
    }

    /**
     * 项目内 Epic 列表（含未挂 Issue 的）
     */
    @GetMapping({"", "/list"})
    public R<List<JiraEpic>> list(@RequestParam("projectId") Long projectId) {
        return R.ok(epicService.selectEpics(projectId));
    }

    /**
     * 创建 Epic（项目内名称唯一；挂载 Issue 走 Issue 编辑的 epicId）
     */
    @PreAuthorize("@permissionChecker.has('jira:epic:add')")
    @PostMapping({"", "/add"})
    public R<JiraEpic> add(@RequestBody JiraEpic epic) {
        epicService.insertEpic(epic);
        return R.ok("新增成功", epic);
    }

    /**
     * 编辑 Epic（名称/颜色/状态/完成度）
     */
    @PreAuthorize("@permissionChecker.has('jira:epic:edit')")
    @PutMapping({"", "/edit"})
    public R<Void> edit(@RequestBody JiraEpic epic) {
        epicService.updateEpic(epic);
        return R.ok();
    }

    /**
     * 批量删除 Epic（引用其的 Issue 置空 epic_id 后逻辑删除）
     */
    @PreAuthorize("@permissionChecker.has('jira:epic:remove')")
    @DeleteMapping({"/{ids}", "/remove/{ids}"})
    public R<Void> remove(@PathVariable("ids") List<Long> ids) {
        epicService.deleteEpics(ids);
        return R.ok();
    }
}
