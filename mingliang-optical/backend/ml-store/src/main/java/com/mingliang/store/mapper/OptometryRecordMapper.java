package com.mingliang.store.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.mingliang.store.entity.OptometryRecord;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface OptometryRecordMapper extends BaseMapper<OptometryRecord> {

    @Update("""
            UPDATE optometry_record SET
                member_id = #{memberId}, store_id = #{storeId}, valid_until = #{validUntil},
                pd_od = #{pdOd}, pd_os = #{pdOs},
                optometrist_id = #{optometristId}, exam_date = #{examDate},
                od_sph = #{odSph}, od_cyl = #{odCyl}, od_axis = #{odAxis},
                od_add = #{odAdd}, od_va = #{odVa},
                os_sph = #{osSph}, os_cyl = #{osCyl}, os_axis = #{osAxis},
                os_add = #{osAdd}, os_va = #{osVa},
                pd = #{pd}, ph_od = #{phOd}, ph_os = #{phOs},
                iop_od = #{iopOd}, iop_os = #{iopOs},
                exam_type = #{examType}, remark = #{remark},
                version = version + 1, owner_user_id = #{ownerUserId},
                owner_name = #{ownerName}, last_modified_by = #{lastModifiedBy},
                update_time = NOW()
            WHERE id = #{id} AND version = #{version}
              AND form_status = 'DRAFT' AND owner_user_id = #{ownerUserId}
            """)
    int updateDraft(OptometryRecord record);

    @Update("""
            UPDATE optometry_record
            SET form_status = 'SUBMITTED', fitting_flag = #{fittingFlag}, risk_level = #{riskLevel},
                risk_reason = #{riskReason}, review_status = #{reviewStatus},
                version = version + 1, last_modified_by = #{lastModifiedBy},
                update_time = NOW()
            WHERE id = #{id} AND version = #{version}
              AND form_status = 'DRAFT' AND owner_user_id = #{ownerUserId}
            """)
    int submitDraft(OptometryRecord record);

    @Delete("""
            DELETE FROM optometry_record
            WHERE id = #{id} AND form_status = 'DRAFT' AND owner_user_id = #{ownerUserId}
            """)
    int discardDraft(@Param("id") Long id, @Param("ownerUserId") Long ownerUserId);
}
