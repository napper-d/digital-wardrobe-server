package com.digitalwardrobe.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

@Data
@TableName("recommendation_item")
public class RecommendationItem {
    private Integer recommendationId;
    /** ORIGINAL / CURRENT / ADOPTED */
    private String setRole;
    private Integer itemId;
    private Integer positionNo;
    private String itemLabel;
}
