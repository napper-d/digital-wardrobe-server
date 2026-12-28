package com.digitalwardrobe.client;

import com.digitalwardrobe.dto.RecommendDtos.ItemReferenceVO;
import com.digitalwardrobe.dto.RecommendDtos.RecommendItemsVO;

/**
 * 搭配推荐子系统对外客户端接口（合并详细设计 4.2.10 RecommendClient 与 4.4.10 RecommendClient）：
 * 衣物管理查询衣物引用情况，模拟试穿读取推荐当前单品。
 */
public interface RecommendClient {

    ItemReferenceVO getItemReference(int itemId);

    RecommendItemsVO getItems(int recommendationId);
}
