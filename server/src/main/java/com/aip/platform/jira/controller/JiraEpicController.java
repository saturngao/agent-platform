package com.aip.platform.jira.controller;

import com.aip.platform.common.R;
import com.aip.platform.jira.board.JiraBoardService;
import com.aip.platform.jira.vo.JiraEpicStatVO;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * JIRA Epic 面板接口（分组统计与完成度）
 */
@RestController
@RequestMapping("/api/jira/epic")
@RequiredArgsConstructor
public class JiraEpicController {

    private final JiraBoardService boardService;

    /**
     * Epic 分组统计：每组 Issue 数 / 完成数 / 完成度%；未挂 Epic 的归入"无 Epic"
     */
    @GetMapping("/stat")
    public R<List<JiraEpicStatVO>> stat(@RequestParam("projectId") Long projectId) {
        return R.ok(boardService.epicStat(projectId));
    }
}
