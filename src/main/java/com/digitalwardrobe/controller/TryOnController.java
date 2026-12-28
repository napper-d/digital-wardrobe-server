package com.digitalwardrobe.controller;

import com.digitalwardrobe.common.BizException;
import com.digitalwardrobe.common.Result;
import com.digitalwardrobe.dto.TryOnDtos.BodyProfileVO;
import com.digitalwardrobe.dto.TryOnDtos.DeletedVO;
import com.digitalwardrobe.dto.TryOnDtos.HistoryDetailVO;
import com.digitalwardrobe.dto.TryOnDtos.HistoryListVO;
import com.digitalwardrobe.dto.TryOnDtos.OutfitDetailVO;
import com.digitalwardrobe.dto.TryOnDtos.OutfitListVO;
import com.digitalwardrobe.dto.TryOnDtos.OutfitRequest;
import com.digitalwardrobe.dto.TryOnDtos.OutfitVO;
import com.digitalwardrobe.dto.TryOnDtos.ProfileCreateRequest;
import com.digitalwardrobe.dto.TryOnDtos.ProfileUpdateRequest;
import com.digitalwardrobe.dto.TryOnDtos.RecordIdRequest;
import com.digitalwardrobe.dto.TryOnDtos.SaveFromRecommendationVO;
import com.digitalwardrobe.dto.TryOnDtos.TryOnCreateRequest;
import com.digitalwardrobe.dto.TryOnDtos.TryOnQueryVO;
import com.digitalwardrobe.dto.TryOnDtos.TryOnTaskVO;
import com.digitalwardrobe.dto.TryOnDtos.VersionRequest;
import com.digitalwardrobe.service.TryOnService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 模拟试穿子系统入口（详细设计 4.4.8：15 个前后端接口）。
 */
@RestController
public class TryOnController {

    private final TryOnService tryOnService;

    public TryOnController(TryOnService tryOnService) {
        this.tryOnService = tryOnService;
    }

    // ==================== 人体档案 ====================

    /** （1）获取人体档案；未建档时 data 为 null */
    @GetMapping("/tryon/profile")
    public Result<BodyProfileVO> getProfile() {
        return Result.ok(tryOnService.getProfile());
    }

    /** （2）建立人体档案 */
    @PostMapping("/tryon/profile/create")
    public Result<BodyProfileVO> createProfile(@RequestBody(required = false) ProfileCreateRequest request) {
        if (request == null || request.photoId() == null) {
            throw BizException.input("photoId", "请先选择人体照片");
        }
        return Result.ok(tryOnService.createProfile(request.photoId()));
    }

    /** （3）修改人体档案 */
    @PostMapping("/tryon/profile/update")
    public Result<BodyProfileVO> updateProfile(@RequestBody(required = false) ProfileUpdateRequest request) {
        if (request == null || request.photoId() == null) {
            throw BizException.input("photoId", "请先选择人体照片");
        }
        if (request.version() == null) {
            throw BizException.input("version", "档案版本不能为空");
        }
        return Result.ok(tryOnService.updateProfile(request.photoId(), request.version()));
    }

    /** （4）删除人体档案 */
    @PostMapping("/tryon/profile/delete")
    public Result<DeletedVO> deleteProfile(@RequestBody(required = false) VersionRequest request) {
        if (request == null || request.version() == null) {
            throw BizException.input("version", "档案版本不能为空");
        }
        return Result.ok(new DeletedVO(tryOnService.deleteProfile(request.version())));
    }

    // ==================== 试穿任务 ====================

    /** （5）创建试穿任务 */
    @PostMapping("/tryon/create")
    public Result<TryOnTaskVO> create(@RequestBody(required = false) TryOnCreateRequest request) {
        return Result.ok(tryOnService.createTask(request));
    }

    /** （6）查询试穿任务 */
    @GetMapping("/tryon/query")
    public Result<TryOnQueryVO> query(@RequestParam(value = "recordId", required = false) Integer recordId) {
        if (recordId == null) {
            throw BizException.input("recordId", "试穿记录编号不能为空");
        }
        return Result.ok(tryOnService.queryTask(recordId));
    }

    /** （7）试穿历史列表 */
    @GetMapping("/tryon/history")
    public Result<HistoryListVO> history(@RequestParam(value = "cursor", required = false, defaultValue = "0") int cursor) {
        return Result.ok(tryOnService.listHistory(cursor));
    }

    /** （8）试穿历史详情 */
    @GetMapping("/tryon/history/detail")
    public Result<HistoryDetailVO> historyDetail(@RequestParam(value = "recordId", required = false) Integer recordId) {
        if (recordId == null) {
            throw BizException.input("recordId", "试穿记录编号不能为空");
        }
        return Result.ok(tryOnService.getHistoryDetail(recordId));
    }

    /** （9）删除试穿历史 */
    @PostMapping("/tryon/history/delete")
    public Result<DeletedVO> deleteHistory(@RequestBody(required = false) RecordIdRequest request) {
        if (request == null || request.recordId() == null) {
            throw BizException.input("recordId", "试穿记录编号不能为空");
        }
        return Result.ok(new DeletedVO(tryOnService.deleteHistory(request.recordId())));
    }

    // ==================== 搭配方案 ====================

    /** （10）搭配列表 */
    @GetMapping("/outfit/list")
    public Result<OutfitListVO> outfitList() {
        return Result.ok(new OutfitListVO(tryOnService.listOutfits()));
    }

    /** （11）新建搭配 */
    @PostMapping("/outfit/create")
    public Result<OutfitVO> createOutfit(@RequestBody(required = false) OutfitRequest request) {
        return Result.ok(tryOnService.createOutfit(request));
    }

    /** （12）搭配详情 */
    @GetMapping("/outfit/detail")
    public Result<OutfitDetailVO> outfitDetail(@RequestParam(value = "outfitId", required = false) Integer outfitId) {
        if (outfitId == null) {
            throw BizException.input("outfitId", "搭配编号不能为空");
        }
        return Result.ok(tryOnService.getOutfitDetail(outfitId));
    }

    /** （13）修改搭配 */
    @PostMapping("/outfit/update")
    public Result<OutfitVO> updateOutfit(@RequestBody(required = false) OutfitRequest request) {
        return Result.ok(tryOnService.updateOutfit(request));
    }

    /** （14）删除搭配 */
    @PostMapping("/outfit/delete")
    public Result<DeletedVO> deleteOutfit(@RequestBody(required = false) OutfitRequest request) {
        if (request == null || request.outfitId() == null) {
            throw BizException.input("outfitId", "搭配编号不能为空");
        }
        return Result.ok(new DeletedVO(tryOnService.deleteOutfit(request.outfitId())));
    }

    /** （15）从推荐保存搭配 */
    @PostMapping("/outfit/from-recommendation")
    public Result<SaveFromRecommendationVO> saveFromRecommendation(@RequestBody(required = false) OutfitRequest request) {
        if (request == null || request.recommendationId() == null) {
            throw BizException.input("recommendationId", "推荐编号不能为空");
        }
        OutfitVO saved = tryOnService.saveFromRecommendation(request);
        return Result.ok(new SaveFromRecommendationVO(saved.outfitId(), request.recommendationId()));
    }
}
