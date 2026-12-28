package com.digitalwardrobe.controller;

import com.digitalwardrobe.common.BizException;
import com.digitalwardrobe.common.Constants;
import com.digitalwardrobe.common.Result;
import com.digitalwardrobe.dto.ClothingDtos.AccessVO;
import com.digitalwardrobe.dto.ClothingDtos.AddVO;
import com.digitalwardrobe.dto.ClothingDtos.AvailableVO;
import com.digitalwardrobe.dto.ClothingDtos.BatchDeleteVO;
import com.digitalwardrobe.dto.ClothingDtos.BatchRestoreVO;
import com.digitalwardrobe.dto.ClothingDtos.DeletePreviewVO;
import com.digitalwardrobe.dto.ClothingDtos.DeleteResultVO;
import com.digitalwardrobe.dto.ClothingDtos.DimensionVO;
import com.digitalwardrobe.dto.ClothingDtos.FilterDTO;
import com.digitalwardrobe.dto.ClothingDtos.IdsRequest;
import com.digitalwardrobe.dto.ClothingDtos.ItemDetailVO;
import com.digitalwardrobe.dto.ClothingDtos.ItemIdRequest;
import com.digitalwardrobe.dto.ClothingDtos.ItemRequest;
import com.digitalwardrobe.dto.ClothingDtos.ListVO;
import com.digitalwardrobe.dto.ClothingDtos.PhotoAccessRequest;
import com.digitalwardrobe.dto.ClothingDtos.PhotoReleaseRequest;
import com.digitalwardrobe.dto.ClothingDtos.PhotoResultRequest;
import com.digitalwardrobe.dto.ClothingDtos.PhotoResultVO;
import com.digitalwardrobe.dto.ClothingDtos.PhotoVO;
import com.digitalwardrobe.dto.ClothingDtos.RecognitionVO;
import com.digitalwardrobe.dto.ClothingDtos.RecognizeRequest;
import com.digitalwardrobe.dto.ClothingDtos.ReleasedVO;
import com.digitalwardrobe.dto.ClothingDtos.TagOptionVO;
import com.digitalwardrobe.dto.ClothingDtos.TagVO;
import com.digitalwardrobe.dto.ClothingDtos.TagsVO;
import com.digitalwardrobe.dto.ClothingDtos.UndoVO;
import com.digitalwardrobe.dto.ClothingDtos.UpdateVO;
import com.digitalwardrobe.dto.ClothingDtos.UploadRequest;
import com.digitalwardrobe.dto.ClothingDtos.WardrobeSummaryVO;
import com.digitalwardrobe.entity.ClothingItem;
import com.digitalwardrobe.service.ClothingService;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 衣物管理子系统入口（详细设计 4.2.8：13 个前后端接口 + 4 个跨子系统接口）。
 */
@RestController
public class ClothingController {

    private final ClothingService clothingService;

    public ClothingController(ClothingService clothingService) {
        this.clothingService = clothingService;
    }

    // ==================== （1）上传图片 ====================

    @PostMapping(value = "/clothing/photo/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Result<PhotoVO> uploadMultipart(@RequestPart(value = "file", required = false) MultipartFile file,
                                           @RequestParam(value = "purpose", required = false) String purpose,
                                           @RequestParam(value = "fileName", required = false) String fileName) {
        Integer code = Constants.purposeCode(purpose);
        if (code == null) {
            throw BizException.input("purpose", "照片用途不合法");
        }
        if (file == null || file.isEmpty()) {
            throw BizException.input("file", "请选择要上传的照片");
        }
        String name = (fileName == null || fileName.isBlank()) ? file.getOriginalFilename() : fileName;
        try {
            return Result.ok(clothingService.uploadPhoto(code, name, file.getBytes()));
        } catch (IOException e) {
            throw BizException.input("file", "照片读取失败，请重新选择");
        }
    }

    @PostMapping(value = "/clothing/photo/upload", consumes = MediaType.APPLICATION_JSON_VALUE)
    public Result<PhotoVO> uploadJson(@RequestBody(required = false) UploadRequest request) {
        if (request == null) {
            throw BizException.input("body", "请求内容不能为空");
        }
        Integer code = Constants.purposeCode(request.purpose());
        if (code == null) {
            throw BizException.input("purpose", "照片用途不合法");
        }
        byte[] content = decodeBase64(request.contentBase64());
        if (content == null || content.length == 0) {
            throw BizException.input("file", "请选择要上传的照片");
        }
        return Result.ok(clothingService.uploadPhoto(code, request.fileName(), content));
    }

    private static byte[] decodeBase64(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        String s = text.trim();
        int comma = s.indexOf(',');
        if (s.startsWith("data:") && comma > 0) {
            s = s.substring(comma + 1);
        }
        try {
            return Base64.getMimeDecoder().decode(s);
        } catch (IllegalArgumentException e) {
            throw BizException.input("contentBase64", "照片内容不是有效的 Base64 编码");
        }
    }

    // ==================== （2）识别衣物属性 ====================

    @PostMapping("/clothing/recognize")
    public Result<RecognitionVO> recognize(@RequestBody(required = false) RecognizeRequest request) {
        if (request == null || request.photoId() == null) {
            throw BizException.input("photoId", "照片编号不能为空");
        }
        return Result.ok(clothingService.recognize(request.photoId()));
    }

    // ==================== （3）衣物列表 ====================

    @GetMapping("/clothing/list")
    public Result<ListVO> list(FilterDTO filters) {
        return Result.ok(clothingService.listItems(filters));
    }

    // ==================== （4）衣物详情 ====================

    @GetMapping("/clothing/detail")
    public Result<ItemDetailVO> detail(@RequestParam(value = "itemId", required = false) Integer itemId) {
        if (itemId == null) {
            throw BizException.input("itemId", "衣物编号不能为空");
        }
        return Result.ok(clothingService.getItemDetail(itemId));
    }

    // ==================== （5）新增衣物 ====================

    @PostMapping("/clothing/add")
    public Result<AddVO> add(@RequestBody(required = false) ItemRequest request) {
        if (request == null) {
            throw BizException.input("body", "请求内容不能为空");
        }
        ClothingItem item = toEntity(request);
        int itemId = clothingService.createItem(item);
        ItemDetailVO detail = clothingService.getItemDetail(itemId);
        WardrobeSummaryVO summary = clothingService.getSummary();
        return Result.ok(new AddVO(itemId, summary.total(), detail.updatedAt()));
    }

    private static ClothingItem toEntity(ItemRequest request) {
        ClothingItem item = new ClothingItem();
        item.setItemId(request.getItemId());
        item.setPhotoId(request.getPhotoId());
        item.setCategoryName(request.getCategory());
        item.setSubcategoryName(request.getSubcategory());
        item.setPrimaryColorName(request.getPrimaryColor());
        item.setSeasons(request.getSeasons());
        item.setRequestId(request.getRequestId());
        item.setUpdatedAt(request.getUpdatedAt());
        return item;
    }

    // ==================== （6）修改衣物 ====================

    @PostMapping("/clothing/update")
    public Result<UpdateVO> update(@RequestBody(required = false) ItemRequest request) {
        if (request == null) {
            throw BizException.input("body", "请求内容不能为空");
        }
        if (request.getItemId() == null) {
            throw BizException.input("itemId", "衣物编号不能为空");
        }
        clothingService.updateItem(toEntity(request));
        ItemDetailVO detail = clothingService.getItemDetail(request.getItemId());
        WardrobeSummaryVO summary = clothingService.getSummary();
        return Result.ok(new UpdateVO(request.getItemId(), detail.updatedAt(), summary.total()));
    }

    // ==================== （7）删除衣物 ====================

    @PostMapping("/clothing/delete")
    public Result<DeleteResultVO> delete(@RequestBody(required = false) ItemIdRequest request) {
        if (request == null || request.itemId() == null) {
            throw BizException.input("itemId", "衣物编号不能为空");
        }
        return Result.ok(clothingService.deleteItem(request.itemId()));
    }

    // ==================== （8）撤销删除 ====================

    @PostMapping("/clothing/undo-delete")
    public Result<UndoVO> undoDelete(@RequestBody(required = false) ItemIdRequest request) {
        if (request == null || request.itemId() == null) {
            throw BizException.input("itemId", "衣物编号不能为空");
        }
        clothingService.restoreItem(request.itemId());
        WardrobeSummaryVO summary = clothingService.getSummary();
        return Result.ok(new UndoVO(request.itemId(), "正常", summary.total()));
    }

    // ==================== （9）批量删除 ====================

    @PostMapping("/clothing/batch-delete")
    public Result<BatchDeleteVO> batchDelete(@RequestBody(required = false) IdsRequest request) {
        if (request == null) {
            throw BizException.input("itemIds", "请选择衣物");
        }
        return Result.ok(clothingService.batchDelete(request.itemIds()));
    }

    // ==================== （10）批量撤销 ====================

    @PostMapping("/clothing/batch-undo")
    public Result<BatchRestoreVO> batchUndo(@RequestBody(required = false) IdsRequest request) {
        if (request == null) {
            throw BizException.input("itemIds", "请选择衣物");
        }
        return Result.ok(clothingService.batchRestoreResult(request.itemIds()));
    }

    // ==================== （11）衣橱统计 ====================

    @GetMapping("/clothing/stats")
    public Result<WardrobeSummaryVO> stats() {
        return Result.ok(clothingService.getSummary());
    }

    // ==================== （12）标签字典 ====================

    @GetMapping("/clothing/tags")
    public Result<TagsVO> tags(@RequestParam(value = "dimension", required = false) String dimension) {
        int dimCode = 0;
        if (dimension != null && !dimension.isBlank()) {
            String d = dimension.trim();
            for (Map.Entry<Integer, String> e : Constants.DIM_NAMES.entrySet()) {
                if (e.getValue().equals(d)) {
                    dimCode = e.getKey();
                    break;
                }
            }
            if (dimCode == 0) {
                throw BizException.input("dimension", "标签维度不合法");
            }
        }
        List<TagVO> all = clothingService.listTagOptions(dimCode);
        Map<String, List<TagOptionVO>> grouped = new LinkedHashMap<>();
        for (Integer code : Constants.DIM_NAMES.keySet()) {
            if (dimCode == 0 || dimCode == code) {
                grouped.put(Constants.DIM_NAMES.get(code), new ArrayList<>());
            }
        }
        for (TagVO t : all) {
            List<TagOptionVO> list = grouped.get(t.dimension());
            if (list != null) {
                list.add(new TagOptionVO(t.tagId(), t.value(), t.parentId()));
            }
        }
        List<DimensionVO> dims = new ArrayList<>();
        for (Map.Entry<String, List<TagOptionVO>> e : grouped.entrySet()) {
            dims.add(new DimensionVO(e.getKey(), e.getValue()));
        }
        return Result.ok(new TagsVO(dims));
    }

    // ==================== （13）删除预览 ====================

    @GetMapping("/clothing/delete-preview")
    public Result<DeletePreviewVO> deletePreview(@RequestParam(value = "itemIds", required = false) List<Integer> itemIds) {
        return Result.ok(clothingService.getDeletePreview(itemIds));
    }

    // ==================== 跨子系统接口 ====================

    /** 模拟试穿查询所选衣物的归属和可用状态 */
    @GetMapping("/clothing/available")
    public Result<AvailableVO> available(@RequestParam(value = "itemIds", required = false) List<Integer> itemIds) {
        return Result.ok(clothingService.checkAvailable(itemIds));
    }

    /** 模拟试穿申请本人照片的临时访问地址 */
    @PostMapping("/photo/access")
    public Result<AccessVO> photoAccess(@RequestBody(required = false) PhotoAccessRequest request) {
        if (request == null || request.photoId() == null) {
            throw BizException.input("photoId", "照片编号不能为空");
        }
        return Result.ok(clothingService.getPhotoAccess(request.photoId(), request.purpose()));
    }

    /** 模拟试穿登记已通过检查的结果图 */
    @PostMapping("/photo/result")
    public Result<PhotoResultVO> photoResult(@RequestBody(required = false) PhotoResultRequest request) {
        if (request == null) {
            throw BizException.input("body", "请求内容不能为空");
        }
        if (request.purpose() != null && !request.purpose().isBlank()) {
            Integer code = Constants.purposeCode(request.purpose());
            if (code == null || code != Constants.PHOTO_PURPOSE_TRYON) {
                throw BizException.input("purpose", "结果图用途必须为试穿结果");
            }
        }
        PhotoVO photo = clothingService.registerResult(request.requestId(), request.tempKey());
        return Result.ok(new PhotoResultVO(photo.photoId()));
    }

    /** 模拟试穿释放不再使用的照片引用 */
    @PostMapping("/photo/release")
    public Result<ReleasedVO> photoRelease(@RequestBody(required = false) PhotoReleaseRequest request) {
        if (request == null || request.photoId() == null) {
            throw BizException.input("photoId", "照片编号不能为空");
        }
        return Result.ok(new ReleasedVO(clothingService.releasePhoto(request.photoId(), request.ref())));
    }
}
