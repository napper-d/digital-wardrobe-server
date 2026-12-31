package com.digitalwardrobe.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.digitalwardrobe.entity.Outfit;
import com.digitalwardrobe.entity.OutfitItem;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 搭配方案与成员明细（outfit / outfit_item）数据访问。
 */
@Mapper
public interface OutfitMapper extends BaseMapper<Outfit> {

    @Select("SELECT * FROM outfit_item WHERE outfit_id = #{outfitId} "
            + "ORDER BY FIELD(slot, '外套', '上装', '裤装', '裙装', '连体装', '套装与专用服装', '家居服', '鞋履', '配饰', '其他'), item_id ASC")
    List<OutfitItem> selectItems(@Param("outfitId") int outfitId);

    @Insert("INSERT INTO outfit_item (outfit_id, item_id, slot) VALUES (#{outfitId}, #{itemId}, #{slot})")
    int insertItem(OutfitItem item);

    @Delete("DELETE FROM outfit_item WHERE outfit_id = #{outfitId}")
    int deleteItems(@Param("outfitId") int outfitId);
}
