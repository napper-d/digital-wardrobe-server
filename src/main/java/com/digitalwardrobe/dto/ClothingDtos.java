package com.digitalwardrobe.dto;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 衣物管理子系统请求/响应对象。
 */
public class ClothingDtos {

    public record UploadRequest(String purpose, String fileName, String contentBase64) {
    }

    public record PhotoVO(Integer photoId, String originalKey, String thumbnailKey, String url, String thumbnailUrl,
                          LocalDateTime expiresAt) {
    }

    public record RecognizeRequest(Integer photoId) {
    }

    public record SuggestionVO(String fieldName, String suggestedValue, Float confidence) {
    }

    public record RecognitionVO(String requestId, Boolean recognized, List<SuggestionVO> suggestions) {
    }

    public record ListItemVO(Integer itemId, String photoUrl, String category, String subcategory,
                             String primaryColor, List<String> seasons, LocalDateTime updatedAt) {
    }

    public record ListVO(List<ListItemVO> items, Integer total, Integer matched, Integer page, Integer size) {
    }

    public record ItemDetailVO(Integer itemId, String photoUrl, String thumbnailUrl, String category,
                               String subcategory, String primaryColor, List<String> seasons, String status,
                               LocalDateTime updatedAt) {
    }

    public static class ItemRequest {
        private Integer itemId;
        private Integer photoId;
        private String category;
        private String subcategory;
        private String primaryColor;
        private List<String> seasons;
        private String requestId;
        private LocalDateTime updatedAt;

        public Integer getItemId() {
            return itemId;
        }

        public void setItemId(Integer itemId) {
            this.itemId = itemId;
        }

        public Integer getPhotoId() {
            return photoId;
        }

        public void setPhotoId(Integer photoId) {
            this.photoId = photoId;
        }

        public String getCategory() {
            return category;
        }

        public void setCategory(String category) {
            this.category = category;
        }

        public String getSubcategory() {
            return subcategory;
        }

        public void setSubcategory(String subcategory) {
            this.subcategory = subcategory;
        }

        public String getPrimaryColor() {
            return primaryColor;
        }

        public void setPrimaryColor(String primaryColor) {
            this.primaryColor = primaryColor;
        }

        public List<String> getSeasons() {
            return seasons;
        }

        public void setSeasons(List<String> seasons) {
            this.seasons = seasons;
        }

        public String getRequestId() {
            return requestId;
        }

        public void setRequestId(String requestId) {
            this.requestId = requestId;
        }

        public LocalDateTime getUpdatedAt() {
            return updatedAt;
        }

        public void setUpdatedAt(LocalDateTime updatedAt) {
            this.updatedAt = updatedAt;
        }
    }

    public record AddVO(Integer itemId, Integer wardrobeCount, LocalDateTime updatedAt) {
    }

    public record UpdateVO(Integer itemId, LocalDateTime updatedAt, Integer wardrobeCount) {
    }

    public record DeleteResultVO(Integer itemId, String status, LocalDateTime deletedAt, LocalDateTime undoDeadline,
                                 Boolean referenced, Integer wardrobeCount) {
    }

    /** 衣物列表筛选条件 */
    public static class FilterDTO {
        private String category;
        private String color;
        private String season;
        private String keyword;
        private String status;
        private Integer page = 1;
        private Integer size = 20;

        public String getCategory() {
            return category;
        }

        public void setCategory(String category) {
            this.category = category;
        }

        public String getColor() {
            return color;
        }

        public void setColor(String color) {
            this.color = color;
        }

        public String getSeason() {
            return season;
        }

        public void setSeason(String season) {
            this.season = season;
        }

        public String getKeyword() {
            return keyword;
        }

        public void setKeyword(String keyword) {
            this.keyword = keyword;
        }

        public String getStatus() {
            return status;
        }

        public void setStatus(String status) {
            this.status = status;
        }

        public Integer getPage() {
            return page;
        }

        public void setPage(Integer page) {
            this.page = page;
        }

        public Integer getSize() {
            return size;
        }

        public void setSize(Integer size) {
            this.size = size;
        }
    }

    public record UndoVO(Integer itemId, String status, Integer wardrobeCount) {
    }

    public record ItemIdRequest(Integer itemId) {
    }

    public record IdsRequest(List<Integer> itemIds) {
    }

    public record BatchDeletedVO(Integer itemId, Boolean referenced) {
    }

    public record BatchFailedVO(Integer itemId, String reason) {
    }

    public record BatchDeleteVO(List<BatchDeletedVO> deleted, List<BatchFailedVO> failed, LocalDateTime undoDeadline,
                                Integer wardrobeCount, Integer limit) {
    }

    public record BatchRestoreVO(List<Integer> restored, List<BatchFailedVO> failed, Integer wardrobeCount) {
    }

    public record CategoryCountVO(String category, Integer count) {
    }

    public record WardrobeSummaryVO(Integer total, List<CategoryCountVO> byCategory, Integer lastEntryCount) {
    }

    public record TagVO(Integer tagId, String value, Integer parentId, String dimension) {
    }

    public record TagOptionVO(Integer tagId, String value, Integer parentId) {
    }

    public record DimensionVO(String dimension, List<TagOptionVO> options) {
    }

    public record TagsVO(List<DimensionVO> dimensions) {
    }

    public record PreviewItemVO(Integer itemId, String thumbnailUrl) {
    }

    public record ReferencedVO(Integer itemId, String reason) {
    }

    public record DeletePreviewVO(Integer count, List<PreviewItemVO> items, List<ReferencedVO> referenced) {
    }

    public record AvailableVO(List<Integer> available, List<Integer> unavailable) {
    }

    public record PhotoAccessRequest(Integer photoId, String purpose) {
    }

    public record AccessVO(String url) {
    }

    public record PhotoResultRequest(String requestId, String tempKey, String purpose) {
    }

    public record PhotoResultVO(Integer photoId) {
    }

    public record PhotoReleaseRequest(Integer photoId, String ref) {
    }

    public record ReleasedVO(Boolean released) {
    }
}
