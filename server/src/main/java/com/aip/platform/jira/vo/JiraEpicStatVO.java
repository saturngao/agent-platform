package com.aip.platform.jira.vo;

import lombok.Data;

/**
 * Epic 面板分组统计（完成度 = 已完成/总数）
 */
@Data
public class JiraEpicStatVO {

    /** EpicID（null = 无 Epic 分组） */
    private Long epicId;

    /** Epic 名称 */
    private String name;

    /** Epic 颜色 */
    private String color;

    /** 组内 Issue 总数 */
    private long total;

    /** 组内已完成数（状态类别 DONE） */
    private long done;

    /** 完成度百分比（0-100，四舍五入取整；spec：4/10 → 40） */
    private int doneRate;
}
