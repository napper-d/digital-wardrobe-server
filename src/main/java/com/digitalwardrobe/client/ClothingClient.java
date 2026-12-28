package com.digitalwardrobe.client;

import com.digitalwardrobe.dto.ClothingDtos.AccessVO;
import com.digitalwardrobe.dto.ClothingDtos.AvailableVO;

import java.util.List;

/**
 * 衣物管理子系统对外客户端接口（对应详细设计 4.4.9 ClothingClient）：
 * 供模拟试穿子系统核验衣物可用性、签发照片地址、登记结果图与释放引用。
 */
public interface ClothingClient {

    AvailableVO checkAvailable(List<Integer> itemIds);

    AccessVO getPhotoAccess(int photoId, String purpose);

    /** 登记已校验的试穿结果图，固定用途为“试穿结果”，返回照片编号（此处取 data.photoId） */
    int registerResult(String requestId, String tempKey);

    boolean releasePhoto(int photoId, String ref);

    /** 实现扩展：取本人可用衣物的照片临时地址，供试穿服务拼装外部请求 */
    AccessVO getItemPhotoAccess(int itemId);
}
