package com.digitalwardrobe.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

@Data
@TableName("outfit_item")
public class OutfitItem {
    private Integer outfitId;
    private Integer itemId;
    /** 部位：外套/上装/下装/鞋履/配饰 */
    private String slot;
}
