package com.digitalwardrobe.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 搭配推荐子系统请求/响应对象。
 */
public class RecommendDtos {

    public record WeatherInput(String source, Long snapshotId, BigDecimal minTempC, String phenomenon,
                               LocalDate weatherDate) {
    }

    public record GenerateRequest(String requestId, String cityId, String occasion, WeatherInput weather) {
    }

    public record WeatherVO(Long snapshotId, String cityId, String cityName, LocalDate weatherDate,
                            BigDecimal minTempC, String phenomenon, String source, LocalDateTime dataAt,
                            List<String> attributions) {
    }

    public record RecItemVO(Integer itemId, String category, String itemLabel, String thumbnailUrl) {
    }

    public record RecommendationVO(Integer recommendationId, String occasion, String status,
                                   LocalDateTime generatedAt, LocalDateTime displayedAt, WeatherVO weather,
                                   List<RecItemVO> items, String reason) {
    }

    public record CurrentRequest(String action, Integer recommendationId) {
    }

    public record ActiveRuleVO(Long ruleId, String type, Integer itemId, String combinationKey,
                               Integer recommendationId, LocalDateTime createdAt) {
    }

    public record CurrentResultVO(RecommendationVO current, List<ActiveRuleVO> activeRules) {
    }

    public record ConfirmDisplayVO(Integer recommendationId, String status, LocalDateTime displayedAt) {
    }

    public record NextRequest(String requestId, Integer recommendationId, List<Integer> expectedItemIds) {
    }

    public record ReplaceRequest(String action, String requestId, Integer recommendationId,
                                 List<Integer> expectedItemIds, Integer itemId, Integer replacementId) {
    }

    public record ReplaceListVO(List<RecItemVO> candidates) {
    }

    public record ReplaceApplyVO(Integer recommendationId, String status, List<RecItemVO> items, String reason) {
    }

    public record RejectRequest(String requestId, Integer recommendationId, List<Integer> expectedItemIds) {
    }

    public record ExcludeRequest(String requestId, Integer recommendationId, Integer itemId,
                                 List<Integer> expectedItemIds) {
    }

    public record RevokeRequest(String requestId, Long ruleId) {
    }

    public record RuleVO(Long ruleId, String type, String combinationKey, Integer itemId, Integer recommendationId,
                         String status, String nextAction) {
    }

    public record RevokeVO(Long ruleId, Boolean active, LocalDateTime revokedAt) {
    }

    public record AdoptRequest(String requestId, Integer recommendationId, List<Integer> expectedItemIds) {
    }

    public record AdoptVO(Integer recommendationId, String status, LocalDateTime adoptedAt,
                          List<Integer> adoptedItemIds) {
    }

    public record StatsFiltersVO(String startDate, String endDate, String timeZone, String occasion,
                                 String phenomenon) {
    }

    public record DailyStatVO(String date, Integer successCount, Integer adoptedCount, Integer rejectedCount,
                              Double adoptionRate) {
    }

    public record OccasionStatVO(String occasion, Integer successCount) {
    }

    public record StatsSummaryVO(StatsFiltersVO filters, String asOf, Integer successCount,
                                 Integer adoptedCount, Integer rejectedCount, Double adoptionRate,
                                 List<DailyStatVO> daily, List<OccasionStatVO> byOccasion) {
    }

    public record StatRowItemVO(Integer itemId, String itemLabel, String thumbnailUrl) {
    }

    public record StatRowVO(Integer recommendationId, LocalDateTime generatedAt, String occasion,
                            String phenomenon, Boolean adopted, Boolean everRejected,
                            List<StatRowItemVO> originalItems) {
    }

    public record StatsDetailVO(String asOf, List<StatRowVO> rows) {
    }

    public record ItemReferenceVO(Integer itemId, Boolean referenced, Integer recommendationId) {
    }

    public record RecommendItemsVO(Integer recommendationId, List<Integer> itemIds) {
    }

    /** 推荐统计查询条件 */
    public static class StatsQuery {
        private String view;
        private String timeZone;
        private String range;
        private String startDate;
        private String endDate;
        private String occasion;
        private String phenomenon;
        private String metric;
        private String day;
        private String asOf;

        public String getView() {
            return view;
        }

        public void setView(String view) {
            this.view = view;
        }

        public String getTimeZone() {
            return timeZone;
        }

        public void setTimeZone(String timeZone) {
            this.timeZone = timeZone;
        }

        public String getRange() {
            return range;
        }

        public void setRange(String range) {
            this.range = range;
        }

        public String getStartDate() {
            return startDate;
        }

        public void setStartDate(String startDate) {
            this.startDate = startDate;
        }

        public String getEndDate() {
            return endDate;
        }

        public void setEndDate(String endDate) {
            this.endDate = endDate;
        }

        public String getOccasion() {
            return occasion;
        }

        public void setOccasion(String occasion) {
            this.occasion = occasion;
        }

        public String getPhenomenon() {
            return phenomenon;
        }

        public void setPhenomenon(String phenomenon) {
            this.phenomenon = phenomenon;
        }

        public String getMetric() {
            return metric;
        }

        public void setMetric(String metric) {
            this.metric = metric;
        }

        public String getDay() {
            return day;
        }

        public void setDay(String day) {
            this.day = day;
        }

        public String getAsOf() {
            return asOf;
        }

        public void setAsOf(String asOf) {
            this.asOf = asOf;
        }
    }
}
