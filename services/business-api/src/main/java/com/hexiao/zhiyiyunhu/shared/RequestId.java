package com.hexiao.zhiyiyunhu.shared;

/** 请求追踪标识，由 RequestIdFilter 写入并在响应头回传。 */
public final class RequestId {

    private static final ThreadLocal<String> HOLDER = new ThreadLocal<>();

    private RequestId() {
    }

    public static void set(String id) {
        HOLDER.set(id);
    }

    public static String current() {
        String id = HOLDER.get();
        return id == null ? "" : id;
    }

    public static void clear() {
        HOLDER.remove();
    }
}
