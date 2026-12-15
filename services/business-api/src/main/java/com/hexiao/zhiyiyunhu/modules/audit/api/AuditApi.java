package com.hexiao.zhiyiyunhu.modules.audit.api;

import com.hexiao.zhiyiyunhu.modules.identity.api.CurrentUserView;
import java.util.Set;

/**
 * 追加式审计写入口。调用方只能记录已认证服务端用户的成功操作；
 * actor 与 trace 不接受 HTTP 请求中的自由值，结果也不由调用方指定。
 */
public interface AuditApi {

    /**
     * 在当前业务事务中追加成功审计。实现必须使用 MANDATORY，禁止独立提交假成功记录。
     */
    void success(CurrentUserView actor, Action action, ObjectType objectType, Long objectId,
                 Long residentId, Metadata metadata);

    enum Action {
        RESIDENT_CREATE,
        RESIDENT_UPDATE,
        ADMISSION_DISCHARGE,
        CARE_TASK_START,
        CARE_TASK_COMPLETE,
        CARE_TASK_CANCEL,
        CARE_TASK_REOPEN,
        CARE_TASK_REASSIGN,
        CARE_TASK_CORRECTION,
        FACILITY_CONFIG_CREATE,
        BED_STATUS_CHANGE
    }

    /** 已登记对象类型；查询遇到未登记类型时默认拒绝。 */
    enum ObjectType {
        RESIDENT,
        RESIDENT_ASSIGNMENT,
        ADMISSION,
        ASSESSMENT,
        CARE_PLAN,
        CARE_TASK,
        AI_REPORT,
        BUILDING,
        FLOOR,
        ROOM,
        BED,
        USER,
        ROLE,
        SYSTEM_CONFIG
    }

    /**
     * 审计详情的封闭结构。版本只能是非负整数，状态只能是已知业务状态码；
     * 没有字符串 detail、姓名、note、报告正文或其他自由文本入口。
     */
    record Metadata(Integer fromVersion, Integer toVersion, String fromStatus, String toStatus) {

        private static final Set<String> STATUSES = Set.of(
                "ACTIVE", "LEFT", "ARCHIVED", "DISCHARGED", "ENABLED", "DISABLED",
                "PENDING", "IN_PROGRESS", "COMPLETED", "CANCELLED");

        public Metadata {
            if (fromVersion != null && fromVersion < 0) {
                throw new IllegalArgumentException("fromVersion 必须是非负整数");
            }
            if (toVersion != null && toVersion < 0) {
                throw new IllegalArgumentException("toVersion 必须是非负整数");
            }
            if (fromStatus != null && !STATUSES.contains(fromStatus)) {
                throw new IllegalArgumentException("fromStatus 不是受控状态码");
            }
            if (toStatus != null && !STATUSES.contains(toStatus)) {
                throw new IllegalArgumentException("toStatus 不是受控状态码");
            }
        }

        public static Metadata empty() {
            return new Metadata(null, null, null, null);
        }
    }
}
