package com.shangcheng.mall.reconciliation.mapper;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.shangcheng.mall.reconciliation.domain.ReconciliationBatchEntity;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface ReconciliationBatchMapper extends BaseMapper<ReconciliationBatchEntity> {

    @Insert("""
            INSERT IGNORE INTO reconciliation_batch
            (batch_no, channel, merchant_id, bill_date, currency, status, window_grace_minutes,
             total_bill_records, total_local_records, matched_count, discrepancy_count, run_count,
             last_operator_id, started_at, created_at, updated_at)
            VALUES
            (#{batchNo}, #{channel}, #{merchantId}, #{billDate}, #{currency}, #{status}, #{windowGraceMinutes},
             0, 0, 0, 0, 0, #{operatorId}, #{now}, #{now}, #{now})
            """)
    int insertIgnore(@Param("batchNo") String batchNo,
                     @Param("channel") String channel,
                     @Param("merchantId") String merchantId,
                     @Param("billDate") LocalDate billDate,
                     @Param("currency") String currency,
                     @Param("status") String status,
                     @Param("windowGraceMinutes") int windowGraceMinutes,
                     @Param("operatorId") Long operatorId,
                     @Param("now") LocalDateTime now);

    @Select("SELECT * FROM reconciliation_batch WHERE batch_no = #{batchNo}")
    ReconciliationBatchEntity findByBatchNo(@Param("batchNo") String batchNo);

    @Select("""
            SELECT * FROM reconciliation_batch
            WHERE channel = #{channel}
              AND merchant_id = #{merchantId}
              AND bill_date = #{billDate}
              AND currency = #{currency}
            FOR UPDATE
            """)
    ReconciliationBatchEntity findByScopeForUpdate(@Param("channel") String channel,
                                                   @Param("merchantId") String merchantId,
                                                   @Param("billDate") LocalDate billDate,
                                                   @Param("currency") String currency);

    @Select("""
            <script>
            SELECT * FROM reconciliation_batch
            <where>
                <if test="channel != null and channel != ''">
                    AND channel = #{channel}
                </if>
                <if test="merchantId != null and merchantId != ''">
                    AND merchant_id = #{merchantId}
                </if>
                <if test="billDate != null">
                    AND bill_date = #{billDate}
                </if>
            </where>
            ORDER BY bill_date DESC, id DESC
            LIMIT #{limit} OFFSET #{offset}
            </script>
            """)
    List<ReconciliationBatchEntity> listBatches(@Param("channel") String channel,
                                                @Param("merchantId") String merchantId,
                                                @Param("billDate") LocalDate billDate,
                                                @Param("offset") int offset,
                                                @Param("limit") int limit);
}
