package com.hexiao.zhiyiyunhu.modules.resident.api;

import java.util.List;

/**
 * 数据范围校验的公开入口。其他模块（护理计划、任务、报告等）通过它判定当前用户能否访问某老人，
 * 不直接查询 resident_assignment 表。
 */
public interface ResidentAccessApi {

    /** 当前用户可访问的老人 ID；SUPERVISOR 返回 null 表示全机构不限。 */
    List<Long> scopedResidentIds(Long actorId, boolean supervisor);

    /** 指定老人是否在其可访问范围内。 */
    boolean canAccess(Long actorId, boolean supervisor, Long residentId);
}
