package com.shangcheng.mall.catalog.mapper;

import java.util.List;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.shangcheng.mall.catalog.domain.ProductEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface ProductMapper extends BaseMapper<ProductEntity> {

    @Select("SELECT * FROM product WHERE status = 'ON_SALE' ORDER BY id ASC LIMIT #{limit} OFFSET #{offset}")
    List<ProductEntity> findOnSalePage(@Param("offset") int offset, @Param("limit") int limit);

    @Select("""
            <script>
            SELECT * FROM product
            WHERE 1 = 1
            <if test="status != null and status != ''">AND status = #{status}</if>
            ORDER BY id DESC
            LIMIT #{limit} OFFSET #{offset}
            </script>
            """)
    List<ProductEntity> findAdminPage(@Param("status") String status,
                                      @Param("offset") int offset,
                                      @Param("limit") int limit);
}
