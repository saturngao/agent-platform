package com.aip.platform.tools.service;

import com.aip.platform.common.PageQuery;
import com.aip.platform.common.PageResult;
import com.aip.platform.tools.core.ToolHandle;
import com.aip.platform.tools.dto.ToolQuery;
import com.aip.platform.tools.entity.ToolDefinition;

import java.util.List;
import java.util.Map;

/**
 * 工具注册中心服务（6.1/6.8，registry spec）
 */
public interface IToolDefinitionService {

    /** 分页查询（类型筛选 + 名称/编码模糊 + 部门数据范围） */
    PageResult<ToolDefinition> selectPage(PageQuery page, ToolQuery query);

    /** 详情（含解析出的可用 ToolHandle 校验，不抛异常） */
    ToolDefinition selectDetail(Long toolId);

    /** 可选工具下拉（启用状态 + 本部门数据范围，智能体/工作流绑定用） */
    List<ToolDefinition> selectOptions();

    /** 新增工具（编码唯一、WORKFLOW/SKILL_SCRIPT 来源校验） */
    int insertTool(ToolDefinition tool);

    /** 修改工具（编码唯一、来源校验） */
    int updateTool(ToolDefinition tool);

    /** 批量删除 */
    int deleteTools(List<Long> toolIds);

    /** 启停工具（停用后不可调用、不出现在可选列表） */
    int changeStatus(Long toolId, Integer status);

    /** 试运行（6.8：输入参数立即执行，返回结果/耗时/错误） */
    Map<String, Object> testRun(Long toolId, String argsJson);

    /** OpenAPI 3.x 导入（6.6：每个 operation 生成一个 CUSTOM_HTTP 工具），返回导入结果 */
    Map<String, Object> importOpenApi(String content);

    /** 按编码查工具（存在性校验用） */
    ToolDefinition selectByCode(String toolCode);

    /** 解析可执行工具（含状态与部门校验，供试运行与运行时复用） */
    ToolHandle resolveHandle(Long toolId);
}
