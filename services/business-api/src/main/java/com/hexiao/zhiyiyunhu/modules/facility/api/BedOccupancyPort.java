package com.hexiao.zhiyiyunhu.modules.facility.api;

/**
 * 床位占用查询端口：由 admission 模块提供实现，facility 只依赖接口。
 * 用于停用床位前校验是否仍有人在住，避免 facility 与 admission 相互注入 service。
 */
public interface BedOccupancyPort {

    boolean isOccupied(Long bedId);
}
