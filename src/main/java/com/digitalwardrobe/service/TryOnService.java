package com.digitalwardrobe.service;

import com.digitalwardrobe.dto.TryOnDtos.BodyProfileVO;
import com.digitalwardrobe.dto.TryOnDtos.HistoryDetailVO;
import com.digitalwardrobe.dto.TryOnDtos.HistoryListVO;
import com.digitalwardrobe.dto.TryOnDtos.OutfitDetailVO;
import com.digitalwardrobe.dto.TryOnDtos.OutfitRequest;
import com.digitalwardrobe.dto.TryOnDtos.OutfitVO;
import com.digitalwardrobe.dto.TryOnDtos.TryOnCreateRequest;
import com.digitalwardrobe.dto.TryOnDtos.TryOnQueryVO;
import com.digitalwardrobe.dto.TryOnDtos.TryOnTaskVO;

import java.util.List;

/**
 * 模拟试穿子系统业务接口（对应详细设计 4.4.7 TryOnServiceImpl 的 15 个方法）。
 */
public interface TryOnService {

    BodyProfileVO getProfile();

    BodyProfileVO createProfile(int photoId);

    BodyProfileVO updateProfile(int photoId, int version);

    boolean deleteProfile(int version);

    TryOnTaskVO createTask(TryOnCreateRequest request);

    TryOnQueryVO queryTask(int recordId);

    HistoryListVO listHistory(int cursor);

    HistoryDetailVO getHistoryDetail(int recordId);

    boolean deleteHistory(int recordId);

    List<OutfitVO> listOutfits();

    OutfitVO createOutfit(OutfitRequest request);

    OutfitDetailVO getOutfitDetail(int outfitId);

    OutfitVO updateOutfit(OutfitRequest request);

    boolean deleteOutfit(int outfitId);

    OutfitVO saveFromRecommendation(OutfitRequest request);
}
