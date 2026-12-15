package com.hexiao.zhiyiyunhu.modules.facility.api;

import java.util.Optional;
import java.util.List;

/** 设施模块对其他模块公开的只读能力。 */
public interface FacilityApi {

    record BedRef(Long bedId, String bedLabel) {
    }

    Optional<BedRef> findEnabledBed(Long bedId);

    /** Sorted enabled-bed catalogue for admission choices. */
    List<BedRef> listEnabledBeds();

    /** 床位所属楼栋—房间的可读标签，如 A栋 2层 201-1。 */
    Optional<String> bedLabel(Long bedId);
}
