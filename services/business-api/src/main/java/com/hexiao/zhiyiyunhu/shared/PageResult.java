package com.hexiao.zhiyiyunhu.shared;

import java.util.List;

/** 列表结构：{items, page, size, total}。 */
public record PageResult<T>(List<T> items, long page, long size, long total) {

    public static <T> PageResult<T> of(List<T> items, long page, long size, long total) {
        return new PageResult<>(items, page, size, total);
    }
}
