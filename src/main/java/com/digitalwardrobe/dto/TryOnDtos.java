package com.digitalwardrobe.dto;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 模拟试穿子系统请求/响应对象。
 */
public class TryOnDtos {

    public record BodyProfileVO(Integer profileId, Integer photoId, Integer version) {
    }

    public record ProfileCreateRequest(Integer photoId) {
    }

    public record ProfileUpdateRequest(Integer photoId, Integer version) {
    }

    public record VersionRequest(Integer version) {
    }

    public record DeletedVO(Boolean deleted) {
    }

    public record TryOnCreateRequest(Integer profileVersion, Integer outfitId, List<Integer> itemIds, String name,
                                     Boolean consent, String requestId) {
    }

    public record TryOnTaskVO(Integer recordId, String status) {
    }

    public record TryOnQueryVO(Integer recordId, Integer resultPhotoId, LocalDateTime completedAt, String status,
                               String resultUrl) {
    }

    public record HistoryItemVO(Integer recordId, Integer resultPhotoId, LocalDateTime completedAt,
                                String resultUrl) {
    }

    public record HistoryListVO(List<HistoryItemVO> items, Integer nextCursor) {
    }

    public record SnapshotVO(Integer outfitId, String name, List<Integer> itemIds) {
    }

    public record SnapshotItemVO(Integer itemId, String itemLabel, String category) {
    }

    public record HistoryDetailVO(Integer recordId, Integer resultPhotoId, LocalDateTime completedAt,
                                  SnapshotVO snapshot, List<SnapshotItemVO> items, String resultUrl) {
    }

    public record RecordIdRequest(Integer recordId) {
    }

    public record OutfitRequest(Integer outfitId, Integer recommendationId, String name, List<Integer> itemIds) {
    }

    public record OutfitVO(Integer outfitId, String name, List<Integer> itemIds) {
    }

    public record OutfitListVO(List<OutfitVO> items) {
    }

    public record OutfitDetailVO(Integer outfitId, String name, List<Integer> itemIds, List<Integer> invalidIds) {
    }

    public record SaveFromRecommendationVO(Integer outfitId, Integer recommendationId) {
    }
}
