package com.aip.platform.jira.vo;

import lombok.Data;

/**
 * 关闭 Sprint 请求：指定未完成 Issue 的去向
 */
@Data
public class JiraSprintCloseVO {

    /**
     * 未完成 Issue 去向："BACKLOG" = 移回 Backlog；否则为移入的目标 SprintID（字符串数字）
     */
    private String moveTo;
}
