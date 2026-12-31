package com.example.utils;

import com.github.pagehelper.PageHelper;

/** 统一分页边界，防止超大 pageSize 拖垮数据库。 */
public final class PageUtils {
    public static final int MAX_PAGE_SIZE = 50;

    private PageUtils() {
    }

    public static void startPage(Integer pageNum, Integer pageSize) {
        int safePageNum = pageNum == null || pageNum < 1 ? 1 : pageNum;
        int safePageSize = pageSize == null || pageSize < 1 ? 10 : Math.min(pageSize, MAX_PAGE_SIZE);
        PageHelper.startPage(safePageNum, safePageSize);
    }
}
