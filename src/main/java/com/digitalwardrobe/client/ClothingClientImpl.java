package com.digitalwardrobe.client;

import com.digitalwardrobe.dto.ClothingDtos.AccessVO;
import com.digitalwardrobe.dto.ClothingDtos.AvailableVO;
import com.digitalwardrobe.service.ClothingService;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 单体部署下通过本地服务调用实现 ClothingClient
 * （语义等同 GET /clothing/available、POST /photo/access、POST /photo/result、POST /photo/release）。
 */
@Component
public class ClothingClientImpl implements ClothingClient {

    private final ClothingService clothingService;

    public ClothingClientImpl(ClothingService clothingService) {
        this.clothingService = clothingService;
    }

    @Override
    public AvailableVO checkAvailable(List<Integer> itemIds) {
        return clothingService.checkAvailable(itemIds);
    }

    @Override
    public AccessVO getPhotoAccess(int photoId, String purpose) {
        return clothingService.getPhotoAccess(photoId, purpose);
    }

    @Override
    public int registerResult(String requestId, String tempKey) {
        return clothingService.registerResult(requestId, tempKey).photoId();
    }

    @Override
    public boolean releasePhoto(int photoId, String ref) {
        return clothingService.releasePhoto(photoId, ref);
    }

    @Override
    public AccessVO getItemPhotoAccess(int itemId) {
        return clothingService.getItemPhotoAccess(itemId);
    }
}
