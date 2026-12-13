package com.aip.platform.pm.util;

import com.aip.platform.common.BusinessException;

import java.util.Locale;

/**
 * 项目内议题编号生成器
 */
public final class IssueKeyGenerator {

    private IssueKeyGenerator() {
    }

    /**
     * 生成形如 PROJ-1 的议题编号
     */
    public static String generate(String projectKey, long issueNo) {
        if (projectKey == null) {
            throw new BusinessException("项目标识不能为空");
        }
        String key = projectKey.trim().toUpperCase(Locale.ROOT);
        if (!key.matches("[A-Z0-9_]{2,32}")) {
            throw new BusinessException("项目标识仅允许 2-32 位大写字母、数字或下划线");
        }
        if (issueNo <= 0) {
            throw new BusinessException("议题序号必须大于 0");
        }
        return key + "-" + issueNo;
    }
}
