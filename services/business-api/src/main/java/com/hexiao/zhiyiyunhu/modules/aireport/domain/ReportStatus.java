package com.hexiao.zhiyiyunhu.modules.aireport.domain;

/**
 * 两条相互独立的状态轴。
 *
 * 执行状态描述 AI 分析本身走到哪一步；审核状态描述主管对某个确定结果做出了什么决定。
 * 二者不得混用一个字段：
 * - AI 读不出文件 → execution = NEEDS_INPUT
 * - 主管看过结果后要求补充资料 → review = NEEDS_MORE_INPUT
 * 前者不是审核结论，后者也不是执行失败。
 */
public final class ReportStatus {

    private ReportStatus() {
    }

    public static final class Execution {
        public static final String DRAFT = "DRAFT";
        public static final String SUBMITTING = "SUBMITTING";
        public static final String QUEUED = "QUEUED";
        public static final String RUNNING = "RUNNING";
        public static final String SUCCEEDED = "SUCCEEDED";
        public static final String FAILED = "FAILED";
        /** AI 无法读取输入，需要用户补充；这不是审核结论。 */
        public static final String NEEDS_INPUT = "NEEDS_INPUT";
        public static final String CANCELLED = "CANCELLED";

        public static final java.util.Set<String> TERMINAL =
                java.util.Set.of(SUCCEEDED, FAILED, NEEDS_INPUT, CANCELLED);
    }

    public static final class Review {
        /** 没有可审核的结果，或结果已作废等待新一轮分析。 */
        public static final String NOT_READY = "NOT_READY";
        public static final String PENDING = "PENDING";
        /** 主管要求补充资料；补充后创建新输入版本重新分析。 */
        public static final String NEEDS_MORE_INPUT = "NEEDS_MORE_INPUT";
        public static final String CONFIRMED = "CONFIRMED";
        public static final String REJECTED = "REJECTED";
    }
}
