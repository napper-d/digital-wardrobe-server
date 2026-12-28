package com.digitalwardrobe.service;

import com.digitalwardrobe.dto.ClothingDtos.AccessVO;
import com.digitalwardrobe.dto.ClothingDtos.AvailableVO;
import com.digitalwardrobe.dto.ClothingDtos.BatchDeleteVO;
import com.digitalwardrobe.dto.ClothingDtos.BatchRestoreVO;
import com.digitalwardrobe.dto.ClothingDtos.DeletePreviewVO;
import com.digitalwardrobe.dto.ClothingDtos.DeleteResultVO;
import com.digitalwardrobe.dto.ClothingDtos.FilterDTO;
import com.digitalwardrobe.dto.ClothingDtos.ItemDetailVO;
import com.digitalwardrobe.dto.ClothingDtos.ListVO;
import com.digitalwardrobe.dto.ClothingDtos.PhotoVO;
import com.digitalwardrobe.dto.ClothingDtos.RecognitionVO;
import com.digitalwardrobe.dto.ClothingDtos.TagVO;
import com.digitalwardrobe.dto.ClothingDtos.WardrobeSummaryVO;
import com.digitalwardrobe.entity.ClothingItem;

import java.util.List;

/**
 * 衣物管理子系统业务接口（对应详细设计 4.2.7 ClothingServiceImpl 的 17 个方法）。
 */
public interface ClothingService {

    PhotoVO uploadPhoto(int purpose, String fileName, byte[] content);

    RecognitionVO recognize(int photoId);

    ListVO listItems(FilterDTO filters);

    ItemDetailVO getItemDetail(int itemId);

    int createItem(ClothingItem item);

    int updateItem(ClothingItem item);

    DeleteResultVO deleteItem(int itemId);

    int restoreItem(int itemId);

    BatchDeleteVO batchDelete(List<Integer> itemIds);

    int batchRestore(List<Integer> itemIds);

    /** 批量撤销并返回逐条结果（对应前端 /clothing/batch-undo 的返回结构） */
    BatchRestoreVO batchRestoreResult(List<Integer> itemIds);

    WardrobeSummaryVO getSummary();

    List<TagVO> listTagOptions(int dimension);

    DeletePreviewVO getDeletePreview(List<Integer> itemIds);

    AvailableVO checkAvailable(List<Integer> itemIds);

    AccessVO getPhotoAccess(int photoId, String purpose);

    PhotoVO registerResult(String requestId, String tempKey);

    boolean releasePhoto(int photoId, String ref);

    /** 供模拟试穿取衣物照片的临时访问地址（实现扩展） */
    AccessVO getItemPhotoAccess(int itemId);
}
