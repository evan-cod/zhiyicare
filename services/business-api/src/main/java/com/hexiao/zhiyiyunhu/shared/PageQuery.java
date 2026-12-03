package com.hexiao.zhiyiyunhu.shared;

/** 分页参数：page 从 1 开始，size 默认 20、最大 100。 */
public record PageQuery(long page, long size) {

    public static final long MAX_SIZE = 100;

    public static PageQuery of(Long page, Long size) {
        long p = page == null || page < 1 ? 1 : page;
        long s = size == null || size < 1 ? 20 : Math.min(size, MAX_SIZE);
        return new PageQuery(p, s);
    }

    public long offset() {
        return (page - 1) * size;
    }
}
