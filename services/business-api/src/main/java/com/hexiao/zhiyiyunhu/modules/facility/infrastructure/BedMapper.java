package com.hexiao.zhiyiyunhu.modules.facility.infrastructure;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.hexiao.zhiyiyunhu.modules.facility.domain.Bed;
import com.hexiao.zhiyiyunhu.modules.facility.api.FacilityApi.BedRef;
import java.util.List;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface BedMapper extends BaseMapper<Bed> {
    @Select("""
            SELECT b.id AS bedId,
                   CONCAT_WS(' ', NULLIF(bu.name, ''), NULLIF(f.name, ''), CONCAT(r.name, '-', b.bed_no)) AS bedLabel
            FROM bed b
            JOIN room r ON r.id=b.room_id
            JOIN floor f ON f.id=r.floor_id
            JOIN building bu ON bu.id=f.building_id
            WHERE b.status='ENABLED'
            ORDER BY b.id
            """)
    List<BedRef> selectEnabledBedChoices();
}
