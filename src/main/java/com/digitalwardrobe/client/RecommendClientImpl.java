package com.digitalwardrobe.client;

import com.digitalwardrobe.dto.RecommendDtos.ItemReferenceVO;
import com.digitalwardrobe.dto.RecommendDtos.RecommendItemsVO;
import com.digitalwardrobe.service.RecommendService;
import org.springframework.stereotype.Component;

/**
 * 单体部署下通过本地服务调用实现 RecommendClient（语义等同 GET /recommend/item-reference、GET /recommend/items）。
 */
@Component
public class RecommendClientImpl implements RecommendClient {

    private final RecommendService recommendService;

    public RecommendClientImpl(RecommendService recommendService) {
        this.recommendService = recommendService;
    }

    @Override
    public ItemReferenceVO getItemReference(int itemId) {
        return recommendService.itemReference(itemId);
    }

    @Override
    public RecommendItemsVO getItems(int recommendationId) {
        return recommendService.getItems(recommendationId);
    }
}
