package com.digitalwardrobe.service;

import com.digitalwardrobe.dto.RecommendDtos.AdoptRequest;
import com.digitalwardrobe.dto.RecommendDtos.AdoptVO;
import com.digitalwardrobe.dto.RecommendDtos.ConfirmDisplayVO;
import com.digitalwardrobe.dto.RecommendDtos.CurrentRequest;
import com.digitalwardrobe.dto.RecommendDtos.CurrentResultVO;
import com.digitalwardrobe.dto.RecommendDtos.ExcludeRequest;
import com.digitalwardrobe.dto.RecommendDtos.GenerateRequest;
import com.digitalwardrobe.dto.RecommendDtos.ItemReferenceVO;
import com.digitalwardrobe.dto.RecommendDtos.NextRequest;
import com.digitalwardrobe.dto.RecommendDtos.RecommendItemsVO;
import com.digitalwardrobe.dto.RecommendDtos.RecommendationVO;
import com.digitalwardrobe.dto.RecommendDtos.RejectRequest;
import com.digitalwardrobe.dto.RecommendDtos.ReplaceApplyVO;
import com.digitalwardrobe.dto.RecommendDtos.ReplaceListVO;
import com.digitalwardrobe.dto.RecommendDtos.ReplaceRequest;
import com.digitalwardrobe.dto.RecommendDtos.RevokeRequest;
import com.digitalwardrobe.dto.RecommendDtos.RevokeVO;
import com.digitalwardrobe.dto.RecommendDtos.RuleVO;
import com.digitalwardrobe.dto.RecommendDtos.StatsQuery;
import com.digitalwardrobe.dto.RecommendDtos.StatsDetailVO;
import com.digitalwardrobe.dto.RecommendDtos.StatsSummaryVO;
import com.digitalwardrobe.dto.RecommendDtos.WeatherVO;

/**
 * 搭配推荐子系统业务接口（对应详细设计 4.3.7 RecommendServiceImpl 的 13 个方法）。
 */
public interface RecommendService {

    RecommendationVO generate(GenerateRequest request);

    /** action=READ 返回 CurrentResultVO，action=CONFIRM_DISPLAY 返回 ConfirmDisplayVO */
    Object current(CurrentRequest request);

    RecommendationVO next(NextRequest request);

    /** action=LIST 返回 ReplaceListVO，action=APPLY 返回 ReplaceApplyVO */
    Object replaceItem(ReplaceRequest request);

    RuleVO reject(RejectRequest request);

    RevokeVO revokeReject(RevokeRequest request);

    RuleVO exclude(ExcludeRequest request);

    RevokeVO revokeExclude(RevokeRequest request);

    AdoptVO adopt(AdoptRequest request);

    /** view=SUMMARY 返回 StatsSummaryVO，view=DETAIL 返回 StatsDetailVO */
    Object getStats(StatsQuery query);

    WeatherVO getWeather(String cityId, boolean refresh);

    ItemReferenceVO itemReference(int itemId);

    RecommendItemsVO getItems(int recommendationId);
}
