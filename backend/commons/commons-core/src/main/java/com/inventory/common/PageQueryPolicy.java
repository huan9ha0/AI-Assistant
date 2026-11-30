package com.inventory.common;

import com.inventory.common.exception.BusinessException;
import com.inventory.common.exception.ErrorCode;

/**
 * 管理列表的查询预算；流水深度浏览使用游标接口。
 */
public final class PageQueryPolicy {

    public static final long MAX_PAGE_SIZE = 100;
    public static final long MAX_OFFSET = 10_000;

    private PageQueryPolicy() {
    }

    /**
     * 在执行分页 SQL 之前检查预算，除法比较避免乘法溢出绕过限制。
     */
    public static void validate(long current, long size) {
        if (current < 1 || size < 1 || size > MAX_PAGE_SIZE) {
            throw new BusinessException(ErrorCode.PARAM_ERROR.getCode(), "页码必须大于0，每页条数必须在1到100之间");
        }
        if (current - 1 > MAX_OFFSET / size) {
            throw new BusinessException(ErrorCode.PARAM_ERROR.getCode(),
                    "查询页数过深，请缩小筛选范围；日志可使用连续翻页");
        }
    }
}
