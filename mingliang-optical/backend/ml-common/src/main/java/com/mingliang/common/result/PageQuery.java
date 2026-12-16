package com.mingliang.common.result;

/**
 * 分页参数工具：统一「页码 ≥1、每页 1~100」的口径。
 * 列表接口约定：请求不带 page 时返回全量数组（兼容聚合/小列表调用），
 * 带 page 时返回 {@link PageResult}。
 */
public final class PageQuery {

    /** 默认每页条数 */
    public static final int DEFAULT_SIZE = 20;

    private PageQuery() {
    }

    public static int page(Integer page) {
        return Math.max(page == null ? 1 : page, 1);
    }

    public static int size(Integer size) {
        return size(size, DEFAULT_SIZE);
    }

    public static int size(Integer size, int defaultSize) {
        int value = size == null ? defaultSize : size;
        return Math.min(Math.max(value, 1), 100);
    }
}
