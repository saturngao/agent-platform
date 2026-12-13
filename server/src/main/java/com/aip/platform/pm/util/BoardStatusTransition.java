package com.aip.platform.pm.util;

import com.aip.platform.common.BusinessException;

import java.util.Set;

/**
 * 看板状态列校验
 */
public final class BoardStatusTransition {

    private static final Set<String> COLUMNS = Set.of("TODO", "IN_PROGRESS", "IN_REVIEW", "DONE");

    private BoardStatusTransition() {
    }

    public static String apply(String currentStatus, String targetStatus) {
        validate(currentStatus);
        validate(targetStatus);
        return targetStatus;
    }

    public static void validate(String status) {
        if (status == null || !COLUMNS.contains(status)) {
            throw new BusinessException("看板状态值不合法");
        }
    }
}
