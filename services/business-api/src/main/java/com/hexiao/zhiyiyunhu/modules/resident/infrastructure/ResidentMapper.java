package com.hexiao.zhiyiyunhu.modules.resident.infrastructure;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.hexiao.zhiyiyunhu.modules.resident.domain.Resident;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface ResidentMapper extends BaseMapper<Resident> {

    @Select("SELECT status FROM resident WHERE id = #{residentId} FOR UPDATE")
    String lockStatus(@Param("residentId") Long residentId);

    @Update("UPDATE resident SET status = #{newStatus}, version = version + 1 "
            + "WHERE id = #{residentId} AND status = #{expectedStatus}")
    int transitionStatus(@Param("residentId") Long residentId, @Param("expectedStatus") String expectedStatus,
                         @Param("newStatus") String newStatus);

}
