package com.digitalwardrobe.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

@Data
@TableName("outfit_item")
public class OutfitItem {
    private Integer outfitId;
    private Integer itemId;
    /** 部位：外套/上装/裤装/裙装/连体装/套装与专用服装/家居服/鞋履/配饰 */
    private String slot;
}
