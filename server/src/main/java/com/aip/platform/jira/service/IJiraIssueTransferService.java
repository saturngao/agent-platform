package com.aip.platform.jira.service;

import org.springframework.web.multipart.MultipartFile;

import java.util.Map;

/**
 * JIRA Issue 导入导出服务（任务组 10，spec reporting）
 *
 * <p>导出：与当前查询一致（列表页筛选 / JQL 走同一查询链路），UTF-8 with BOM + RFC4180 转义，
 * 数据权限同列表；导入：模板下载、逐行校验（错误带行号与列名）、任一行失败整批回滚、
 * 单次上限 1000 行。</p>
 */
public interface IJiraIssueTransferService {

    /**
     * 导出当前查询结果为 CSV 字节（BOM + CRLF）
     *
     * @param query 列表页筛选条件（与 /api/jira/issue 列表一致）
     * @param jql   JQL（与 /api/jira/search 一致，非空时优先）
     */
    byte[] exportCsv(com.aip.platform.jira.entity.JiraIssue query, String jql);

    /**
     * 导入模板（列头 + 示例行），UTF-8 with BOM
     */
    byte[] importTemplate();

    /**
     * CSV 批量导入创建 Issue：全部校验通过才落库，任一行失败整批拒绝
     *
     * @param projectId 目标项目
     * @param file      上传的 CSV 文件
     * @return {imported: 导入行数, issueNos: 生成的 Issue 编号列表}
     */
    Map<String, Object> importCsv(Long projectId, MultipartFile file);
}
