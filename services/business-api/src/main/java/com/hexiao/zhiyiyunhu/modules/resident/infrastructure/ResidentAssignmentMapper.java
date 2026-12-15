package com.hexiao.zhiyiyunhu.modules.resident.infrastructure;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.hexiao.zhiyiyunhu.modules.resident.domain.ResidentAssignment;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface ResidentAssignmentMapper extends BaseMapper<ResidentAssignment> {

    /** 护理员当前有效分配的老人 ID；未来和已过期记录均不进入数据范围。 */
    @Select("""
            SELECT DISTINCT resident_id FROM resident_assignment
            WHERE caregiver_id = #{caregiverId} AND status = 'ACTIVE'
              AND start_date <= DATE(UTC_TIMESTAMP() + INTERVAL 8 HOUR)
              AND (end_date IS NULL OR end_date >= DATE(UTC_TIMESTAMP() + INTERVAL 8 HOUR))
            """)
    List<Long> selectActiveResidentIds(@Param("caregiverId") Long caregiverId);

    @Select("""
            SELECT COUNT(*) FROM resident_assignment
            WHERE resident_id = #{residentId} AND caregiver_id = #{caregiverId} AND status = 'ACTIVE'
              AND start_date <= DATE(UTC_TIMESTAMP() + INTERVAL 8 HOUR)
              AND (end_date IS NULL OR end_date >= DATE(UTC_TIMESTAMP() + INTERVAL 8 HOUR))
            """)
    int countActive(@Param("residentId") Long residentId, @Param("caregiverId") Long caregiverId);

    /** 分配计划查重仍检查全部 ACTIVE 记录，不能因尚未生效而重复创建。 */
    @Select("""
            SELECT COUNT(*) FROM resident_assignment
            WHERE resident_id = #{residentId} AND caregiver_id = #{caregiverId} AND status = 'ACTIVE'
            """)
    int countActiveStatus(@Param("residentId") Long residentId, @Param("caregiverId") Long caregiverId);
}
