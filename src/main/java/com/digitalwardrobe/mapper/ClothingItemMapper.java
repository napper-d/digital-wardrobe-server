package com.digitalwardrobe.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.digitalwardrobe.entity.ClothingItem;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface ClothingItemMapper extends BaseMapper<ClothingItem> {
}
