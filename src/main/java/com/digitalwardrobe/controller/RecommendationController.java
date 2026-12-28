package com.digitalwardrobe.controller;

import com.digitalwardrobe.common.Result;
import com.digitalwardrobe.dto.RecommendDtos.AdoptRequest;
import com.digitalwardrobe.dto.RecommendDtos.AdoptVO;
import com.digitalwardrobe.dto.RecommendDtos.CurrentRequest;
import com.digitalwardrobe.dto.RecommendDtos.ExcludeRequest;
import com.digitalwardrobe.dto.RecommendDtos.GenerateRequest;
import com.digitalwardrobe.dto.RecommendDtos.ItemReferenceVO;
import com.digitalwardrobe.dto.RecommendDtos.NextRequest;
import com.digitalwardrobe.dto.RecommendDtos.RecommendItemsVO;
import com.digitalwardrobe.dto.RecommendDtos.RecommendationVO;
import com.digitalwardrobe.dto.RecommendDtos.RejectRequest;
import com.digitalwardrobe.dto.RecommendDtos.ReplaceRequest;
import com.digitalwardrobe.dto.RecommendDtos.RevokeRequest;
import com.digitalwardrobe.dto.RecommendDtos.RevokeVO;
import com.digitalwardrobe.dto.RecommendDtos.RuleVO;
import com.digitalwardrobe.dto.RecommendDtos.StatsQuery;
import com.digitalwardrobe.dto.RecommendDtos.WeatherVO;
import com.digitalwardrobe.service.RecommendService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 搭配推荐子系统入口（详细设计 4.3.8：11 个前后端接口 + 2 个跨子系统接口）。
 */
@RestController
public class RecommendationController {

    private final RecommendService recommendService;

    public RecommendationController(RecommendService recommendService) {
        this.recommendService = recommendService;
    }

    /** （1）生成推荐 */
    @PostMapping("/recommendations")
    public Result<RecommendationVO> generate(@RequestBody(required = false) GenerateRequest request) {
        return Result.ok(recommendService.generate(request));
    }

    /** （2）当前推荐（READ / CONFIRM_DISPLAY） */
    @PostMapping("/recommendations/current")
    public Result<Object> current(@RequestBody(required = false) CurrentRequest request) {
        return Result.ok(recommendService.current(request));
    }

    /** （3）换一套推荐 */
    @PostMapping("/recommendations/next")
    public Result<RecommendationVO> next(@RequestBody(required = false) NextRequest request) {
        return Result.ok(recommendService.next(request));
    }

    /** （4）单件替换（LIST / APPLY） */
    @PostMapping("/recommendations/replace")
    public Result<Object> replace(@RequestBody(required = false) ReplaceRequest request) {
        return Result.ok(recommendService.replaceItem(request));
    }

    /** （5）拒绝整套推荐 */
    @PostMapping("/recommendations/reject")
    public Result<RuleVO> reject(@RequestBody(required = false) RejectRequest request) {
        return Result.ok(recommendService.reject(request));
    }

    /** （6）撤销拒绝操作 */
    @PostMapping("/recommendations/reject/revoke")
    public Result<RevokeVO> revokeReject(@RequestBody(required = false) RevokeRequest request) {
        return Result.ok(recommendService.revokeReject(request));
    }

    /** （7）排除单件 */
    @PostMapping("/recommendations/exclude")
    public Result<RuleVO> exclude(@RequestBody(required = false) ExcludeRequest request) {
        return Result.ok(recommendService.exclude(request));
    }

    /** （8）撤销排除操作 */
    @PostMapping("/recommendations/exclude/revoke")
    public Result<RevokeVO> revokeExclude(@RequestBody(required = false) RevokeRequest request) {
        return Result.ok(recommendService.revokeExclude(request));
    }

    /** （9）采用搭配 */
    @PostMapping("/recommendations/adopt")
    public Result<AdoptVO> adopt(@RequestBody(required = false) AdoptRequest request) {
        return Result.ok(recommendService.adopt(request));
    }

    /** （10）推荐统计 */
    @GetMapping("/recommendations/stats")
    public Result<Object> stats(@RequestParam(value = "view", required = false) String view,
                                @RequestParam(value = "timeZone", required = false) String timeZone,
                                @RequestParam(value = "range", required = false) String range,
                                @RequestParam(value = "startDate", required = false) String startDate,
                                @RequestParam(value = "endDate", required = false) String endDate,
                                @RequestParam(value = "occasion", required = false) String occasion,
                                @RequestParam(value = "phenomenon", required = false) String phenomenon,
                                @RequestParam(value = "metric", required = false) String metric,
                                @RequestParam(value = "day", required = false) String day,
                                @RequestParam(value = "asOf", required = false) String asOf) {
        StatsQuery q = new StatsQuery();
        q.setView(view);
        q.setTimeZone(timeZone);
        q.setRange(range);
        q.setStartDate(startDate);
        q.setEndDate(endDate);
        q.setOccasion(occasion);
        q.setPhenomenon(phenomenon);
        q.setMetric(metric);
        q.setDay(day);
        q.setAsOf(asOf);
        return Result.ok(recommendService.getStats(q));
    }

    /** （11）查询天气 */
    @GetMapping("/recommendations/weather")
    public Result<WeatherVO> weather(@RequestParam(value = "cityId", required = false) String cityId,
                                     @RequestParam(value = "refresh", required = false, defaultValue = "false") boolean refresh) {
        return Result.ok(recommendService.getWeather(cityId, refresh));
    }

    /** 跨子系统（1）衣物引用检查（供衣物管理子系统） */
    @GetMapping("/recommend/item-reference")
    public Result<ItemReferenceVO> itemReference(@RequestParam("itemId") int itemId) {
        return Result.ok(recommendService.itemReference(itemId));
    }

    /** 跨子系统（2）读取本人推荐的当前单品（供模拟试穿子系统） */
    @GetMapping("/recommend/items")
    public Result<RecommendItemsVO> getItems(@RequestParam("recommendationId") int recommendationId) {
        return Result.ok(recommendService.getItems(recommendationId));
    }
}
