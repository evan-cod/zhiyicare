package com.hexiao.zhiyiyunhu.modules.resident.infrastructure;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.hexiao.zhiyiyunhu.modules.resident.domain.ResidentAssignment;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface ResidentAssignmentMapper extends BaseMapper<ResidentAssignment> {

    /** 护理员当前有效分配的老人 ID。 */
    @Select("""
            SELECT DISTINCT resident_id FROM resident_assignment
            WHERE caregiver_id = #{caregiverId} AND status = 'ACTIVE'
            """)
    List<Long> selectActiveResidentIds(@Param("caregiverId") Long caregiverId);

    @Select("""
            SELECT COUNT(*) FROM resident_assignment
            WHERE resident_id = #{residentId} AND caregiver_id = #{caregiverId} AND status = 'ACTIVE'
            """)
    int countActive(@Param("residentId") Long residentId, @Param("caregiverId") Long caregiverId);
}
