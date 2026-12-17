package com.aip.platform.tools.controller;

import com.aip.platform.common.PageQuery;
import com.aip.platform.common.PageResult;
import com.aip.platform.common.R;
import com.aip.platform.tools.dto.ToolQuery;
import com.aip.platform.tools.entity.ToolDefinition;
import com.aip.platform.tools.service.IToolDefinitionService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 工具注册中心接口（6.8，registry spec）
 */
@RestController
@RequestMapping("/api/tools")
@RequiredArgsConstructor
public class ToolDefinitionController {

    private final IToolDefinitionService toolService;

    /** 工具列表（分页，类型筛选） */
    @GetMapping({"", "/list"})
    public R<PageResult<ToolDefinition>> list(ToolQuery query, PageQuery page) {
        return R.ok(toolService.selectPage(page, query));
    }

    /** 可选工具下拉（启用 + 本部门数据范围） */
    @GetMapping("/options")
    public R<List<ToolDefinition>> options() {
        return R.ok(toolService.selectOptions());
    }

    /** 工具详情 */
    @GetMapping("/{toolId}")
    public R<ToolDefinition> detail(@PathVariable("toolId") Long toolId) {
        ToolDefinition tool = toolService.selectDetail(toolId);
        if (tool == null) {
            return R.fail("工具不存在");
        }
        return R.ok(tool);
    }

    /** 新增工具（编码唯一、来源校验） */
    @PostMapping
    public R<Void> add(@RequestBody ToolDefinition tool) {
        toolService.insertTool(tool);
        return R.ok();
    }

    /** 修改工具 */
    @PutMapping
    public R<Void> edit(@RequestBody ToolDefinition tool) {
        toolService.updateTool(tool);
        return R.ok();
    }

    /** 删除工具（ids 逗号分隔） */
    @DeleteMapping("/{ids}")
    public R<Void> remove(@PathVariable("ids") List<Long> ids) {
        toolService.deleteTools(ids);
        return R.ok();
    }

    /** 启停工具 */
    @PutMapping("/{toolId}/status/{status}")
    public R<Void> changeStatus(@PathVariable("toolId") Long toolId,
                                @PathVariable("status") Integer status) {
        toolService.changeStatus(toolId, status);
        return R.ok();
    }

    /** 试运行（6.8：输入参数立即执行，展示结果/耗时/错误） */
    @PostMapping("/{toolId}/test")
    public R<Map<String, Object>> test(@PathVariable("toolId") Long toolId,
                                       @RequestBody Map<String, String> body) {
        return R.ok(toolService.testRun(toolId, body.get("args")));
    }

    /** OpenAPI 3.x 导入（6.6：每个 operation 生成一个 CUSTOM_HTTP 工具） */
    @PostMapping("/import/openapi")
    public R<Map<String, Object>> importOpenApi(@RequestBody Map<String, String> body) {
        return R.ok(toolService.importOpenApi(body.get("content")));
    }
}
