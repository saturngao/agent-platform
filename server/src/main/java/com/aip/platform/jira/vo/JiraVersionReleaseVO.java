package com.aip.platform.jira.vo;

import lombok.Data;

/**
 * 版本发布入参
 */
@Data
public class JiraVersionReleaseVO {

    /** 允许遗留未完成 Issue（spec：修复版本未完成 Issue 已被移出或明确允许遗留） */
    private Boolean allowLeftover;
}
