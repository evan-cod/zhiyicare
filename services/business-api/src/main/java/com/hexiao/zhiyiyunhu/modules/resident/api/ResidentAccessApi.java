package com.hexiao.zhiyiyunhu.modules.resident.api;

import java.util.List;
import java.util.Map;

/**
 * 数据范围校验的公开入口。其他模块（护理计划、任务、报告等）通过它判定当前用户能否访问某老人，
 * 不直接查询 resident_assignment 表。
 */
public interface ResidentAccessApi {

    /** 当前用户可访问的老人 ID；SUPERVISOR 返回 null 表示全机构不限。 */
    List<Long> scopedResidentIds(Long actorId, boolean supervisor);

    /** 在当前数据范围内批量读取展示名，不返回档案字段。 */
    Map<Long, String> visibleNames(Long actorId, boolean supervisor, List<Long> ids);

    /** 在当前事务中锁定档案并读取状态；不存在返回 null。 */
    String lockResidentStatus(Long residentId);

    /** 条件更新档案生命周期状态；调用方必须先持有同一档案行锁。 */
    boolean transitionResidentStatus(Long residentId, String expectedStatus, String newStatus);

    /** 在当前事务中锁定档案行；返回时仅当老人仍为 ACTIVE 才为 true。 */
    boolean lockActiveResident(Long residentId);

    /** 指定老人是否在其可访问范围内。 */
    boolean canAccess(Long actorId, boolean supervisor, Long residentId);
}
