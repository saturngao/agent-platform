package com.aip.platform.jira.controller;

import com.aip.platform.common.R;
import com.aip.platform.jira.board.JiraBoardService;
import com.aip.platform.jira.entity.JiraBoard;
import com.aip.platform.jira.entity.JiraBoardColumn;
import com.aip.platform.jira.vo.JiraBoardQuery;
import com.aip.platform.jira.vo.JiraCardMoveVO;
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
import java.util.Map;

/**
 * JIRA 看板接口（列配置 / 数据聚合 / 拖拽转迁与排序）
 *
 * <p>看板与列的数据查询走登录态 + 项目数据权限；看板/列配置变更与卡片拖拽
 * 分别需 {@code jira:sprint:edit}（敏捷配置）与 {@code jira:issue:edit}（Issue 状态变更）。</p>
 */
@RestController
@RequestMapping("/api/jira/board")
@RequiredArgsConstructor
public class JiraBoardController {

    private final JiraBoardService boardService;

    /**
     * 项目看板列表（含列配置）
     */
    @GetMapping({"", "/list"})
    public R<List<JiraBoard>> list(@RequestParam("projectId") Long projectId) {
        return R.ok(boardService.listBoards(projectId));
    }

    /**
     * 创建看板（按项目状态自动生成列）
     */
    @PreAuthorize("@permissionChecker.has('jira:sprint:edit')")
    @PostMapping({"", "/add"})
    public R<JiraBoard> add(@RequestBody JiraBoard board) {
        boardService.createBoard(board);
        return R.ok("新增成功", board);
    }

    /**
     * 编辑看板（名称/类型/泳道）
     */
    @PreAuthorize("@permissionChecker.has('jira:sprint:edit')")
    @PutMapping({"", "/edit"})
    public R<Void> edit(@RequestBody JiraBoard board) {
        boardService.updateBoard(board);
        return R.ok();
    }

    /**
     * 删除看板（连带列配置）
     */
    @PreAuthorize("@permissionChecker.has('jira:sprint:edit')")
    @DeleteMapping({"/{boardId}", "/remove/{boardId}"})
    public R<Void> remove(@PathVariable("boardId") Long boardId) {
        boardService.deleteBoard(boardId);
        return R.ok();
    }

    /**
     * 新增看板列（状态一一映射校验）
     */
    @PreAuthorize("@permissionChecker.has('jira:sprint:edit')")
    @PostMapping("/column")
    public R<JiraBoardColumn> addColumn(@RequestBody JiraBoardColumn column) {
        boardService.insertColumn(column);
        return R.ok("新增成功", column);
    }

    /**
     * 编辑看板列（名称/WIP 上限/排序/映射状态）
     */
    @PreAuthorize("@permissionChecker.has('jira:sprint:edit')")
    @PutMapping("/column")
    public R<Void> editColumn(@RequestBody JiraBoardColumn column) {
        boardService.updateColumn(column);
        return R.ok();
    }

    /**
     * 删除看板列（不影响 Issue 本身）
     */
    @PreAuthorize("@permissionChecker.has('jira:sprint:edit')")
    @DeleteMapping("/column/{columnId}")
    public R<Void> removeColumn(@PathVariable("columnId") Long columnId) {
        boardService.deleteColumn(columnId);
        return R.ok();
    }

    /**
     * 看板数据：列（含卡片数/超 WIP 标记）+ 卡片（列内按 rank 排序）。
     * 快速筛选：assigneeId（只看我的，前端传当前用户）/ issueTypeId（仅缺陷）/ epicId / labelId。
     */
    @GetMapping("/data")
    public R<Map<String, Object>> data(@RequestParam("boardId") Long boardId,
                                       @RequestParam(value = "sprintId", required = false) Long sprintId,
                                       @RequestParam(value = "assigneeId", required = false) Long assigneeId,
                                       @RequestParam(value = "issueTypeId", required = false) Long issueTypeId,
                                       @RequestParam(value = "epicId", required = false) Long epicId,
                                       @RequestParam(value = "labelId", required = false) Long labelId) {
        JiraBoardQuery query = new JiraBoardQuery();
        query.setSprintId(sprintId);
        query.setAssigneeId(assigneeId);
        query.setIssueTypeId(issueTypeId);
        query.setEpicId(epicId);
        query.setLabelId(labelId);
        return R.ok(boardService.loadBoardData(boardId, query));
    }

    /**
     * 跨列拖拽卡片（转迁 + 落点排序持久化；被拒回弹由前端重取数据实现）
     */
    @PreAuthorize("@permissionChecker.has('jira:issue:edit')")
    @PutMapping("/card/move")
    public R<Integer> moveCard(@RequestBody JiraCardMoveVO body) {
        if (body == null || body.getIssueId() == null || body.getColumnId() == null) {
            return R.fail("卡片与目标列不能为空");
        }
        return R.ok(boardService.moveCard(body.getIssueId(), body.getColumnId(),
                body.getPrevIssueId(), body.getNextIssueId()));
    }
}
