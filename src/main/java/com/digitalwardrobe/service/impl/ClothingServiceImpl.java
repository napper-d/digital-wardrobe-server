package com.digitalwardrobe.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.digitalwardrobe.client.RecommendClient;
import com.digitalwardrobe.common.BizException;
import com.digitalwardrobe.common.Constants;
import com.digitalwardrobe.common.ErrorCode;
import com.digitalwardrobe.common.ImageUtil;
import com.digitalwardrobe.common.UserContextHolder;
import com.digitalwardrobe.config.AppProperties;
import com.digitalwardrobe.dto.ClothingDtos.AccessVO;
import com.digitalwardrobe.dto.ClothingDtos.AvailableVO;
import com.digitalwardrobe.dto.ClothingDtos.BatchDeleteVO;
import com.digitalwardrobe.dto.ClothingDtos.BatchDeletedVO;
import com.digitalwardrobe.dto.ClothingDtos.BatchFailedVO;
import com.digitalwardrobe.dto.ClothingDtos.BatchRestoreVO;
import com.digitalwardrobe.dto.ClothingDtos.CategoryCountVO;
import com.digitalwardrobe.dto.ClothingDtos.DeletePreviewVO;
import com.digitalwardrobe.dto.ClothingDtos.DeleteResultVO;
import com.digitalwardrobe.dto.ClothingDtos.FilterDTO;
import com.digitalwardrobe.dto.ClothingDtos.ItemDetailVO;
import com.digitalwardrobe.dto.ClothingDtos.ListItemVO;
import com.digitalwardrobe.dto.ClothingDtos.ListVO;
import com.digitalwardrobe.dto.ClothingDtos.PhotoVO;
import com.digitalwardrobe.dto.ClothingDtos.PreviewItemVO;
import com.digitalwardrobe.dto.ClothingDtos.RecognitionVO;
import com.digitalwardrobe.dto.ClothingDtos.ReferencedVO;
import com.digitalwardrobe.dto.ClothingDtos.SuggestionVO;
import com.digitalwardrobe.dto.ClothingDtos.TagVO;
import com.digitalwardrobe.dto.ClothingDtos.WardrobeSummaryVO;
import com.digitalwardrobe.entity.BodyProfile;
import com.digitalwardrobe.entity.ClothingItem;
import com.digitalwardrobe.entity.Photo;
import com.digitalwardrobe.entity.RecognitionSuggestion;
import com.digitalwardrobe.entity.TagOption;
import com.digitalwardrobe.entity.TryOnRecord;
import com.digitalwardrobe.entity.User;
import com.digitalwardrobe.entity.Wardrobe;
import com.digitalwardrobe.external.RecognitionClient;
import com.digitalwardrobe.mapper.BodyProfileMapper;
import com.digitalwardrobe.mapper.ClothingItemMapper;
import com.digitalwardrobe.mapper.PhotoMapper;
import com.digitalwardrobe.mapper.RecognitionSuggestionMapper;
import com.digitalwardrobe.mapper.TagOptionMapper;
import com.digitalwardrobe.mapper.TryOnRecordMapper;
import com.digitalwardrobe.mapper.UserMapper;
import com.digitalwardrobe.mapper.WardrobeMapper;
import com.digitalwardrobe.service.ClothingService;
import com.digitalwardrobe.storage.ObjectStorage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 衣物管理子系统业务实现（对应详细设计 4.2.7 ClothingServiceImpl 的 17 个方法）。
 */
@Service
public class ClothingServiceImpl implements ClothingService {
    private static final Logger log = LoggerFactory.getLogger(ClothingServiceImpl.class);
    private static final long MAX_UPLOAD_BYTES = 10L * 1024 * 1024;

    private final WardrobeMapper wardrobeMapper;
    private final ClothingItemMapper clothingItemMapper;
    private final PhotoMapper photoMapper;
    private final TagOptionMapper tagOptionMapper;
    private final RecognitionSuggestionMapper suggestionMapper;
    private final RecommendClient recommendClient;
    private final RecognitionClient recognitionClient;
    private final ObjectStorage storage;
    private final AppProperties props;
    private final BodyProfileMapper bodyProfileMapper;
    private final TryOnRecordMapper tryOnRecordMapper;
    private final UserMapper userMapper;

    public ClothingServiceImpl(WardrobeMapper wardrobeMapper, ClothingItemMapper clothingItemMapper,
                               PhotoMapper photoMapper, TagOptionMapper tagOptionMapper,
                               RecognitionSuggestionMapper suggestionMapper, RecommendClient recommendClient,
                               RecognitionClient recognitionClient, ObjectStorage storage,
                               AppProperties props,
                               BodyProfileMapper bodyProfileMapper, TryOnRecordMapper tryOnRecordMapper,
                               UserMapper userMapper) {
        this.wardrobeMapper = wardrobeMapper;
        this.clothingItemMapper = clothingItemMapper;
        this.photoMapper = photoMapper;
        this.tagOptionMapper = tagOptionMapper;
        this.suggestionMapper = suggestionMapper;
        this.recommendClient = recommendClient;
        this.recognitionClient = recognitionClient;
        this.storage = storage;
        this.props = props;
        this.bodyProfileMapper = bodyProfileMapper;
        this.tryOnRecordMapper = tryOnRecordMapper;
        this.userMapper = userMapper;
    }

    private int uid() {
        return UserContextHolder.getUserId();
    }

    // ==================== （1）上传图片 ====================

    @Override
    @Transactional
    public PhotoVO uploadPhoto(int purpose, String fileName, byte[] content) {
        if (!Constants.PHOTO_PURPOSE_NAMES.containsKey(purpose)) {
            throw BizException.input("purpose", "照片用途不合法");
        }
        if (content == null || content.length == 0) {
            throw BizException.input("file", "请选择要上传的照片");
        }
        if (content.length > MAX_UPLOAD_BYTES) {
            throw new BizException(ErrorCode.INPUT_INVALID, "照片大小不能超过 10 MB，请重新选择", ErrorCode.field("file"));
        }
        String ext = extensionOf(fileName);
        String detected = detectImageType(content);
        if (detected == null) {
            throw new BizException(ErrorCode.INPUT_INVALID, "照片格式不正确，仅支持 JPG、PNG 格式", ErrorCode.field("file"));
        }
        if (!"jpg".equals(ext) && !"jpeg".equals(ext) && !"png".equals(ext)) {
            throw new BizException(ErrorCode.INPUT_INVALID, "仅支持 JPG、PNG 格式的照片", ErrorCode.field("fileName"));
        }
        if (!ext.equals(detected) && !("jpeg".equals(ext) && "jpg".equals(detected))) {
            throw new BizException(ErrorCode.INPUT_INVALID, "照片内容与文件扩展名不一致", ErrorCode.field("fileName"));
        }
        String storeExt = "jpg".equals(detected) ? "jpg" : "png";
        int userId = uid();
        LocalDateTime now = LocalDateTime.now().withNano(0);

        Photo photo = new Photo();
        photo.setOwnerId(userId);
        photo.setPurpose(purpose);
        photo.setItemId(null);
        photo.setOriginalKey("");
        photo.setThumbnailKey("");
        photo.setStatus(Constants.PHOTO_STATUS_TEMP);
        photo.setCreatedAt(now);
        photoMapper.insert(photo);

        String datePath = now.format(DateTimeFormatter.ofPattern("yyyy/MMdd"));
        String base = String.format("photo/%s/u%d-%04d", datePath, userId, photo.getPhotoId());
        String originalKey = base + "." + storeExt;
        String thumbnailKey = base + "-t." + storeExt;
        byte[] thumb = ImageUtil.thumbnail(content, storeExt, 480);
        try {
            storage.put(originalKey, content, "png".equals(storeExt) ? "image/png" : "image/jpeg");
            storage.put(thumbnailKey, thumb, "png".equals(storeExt) ? "image/png" : "image/jpeg");
        } catch (Exception e) {
            log.error("照片写入对象存储失败 userId={} size={} err={}", userId, content.length, e.getMessage());
            throw new BizException(ErrorCode.UPLOAD_FAILED, ErrorCode.UPLOAD_FAILED_MSG);
        }
        photo.setOriginalKey(originalKey);
        photo.setThumbnailKey(thumbnailKey);
        photoMapper.updateById(photo);
        return toPhotoVO(photo, now.plusSeconds(props.getAccessUrlTtlSeconds()));
    }

    private static String extensionOf(String fileName) {
        if (fileName == null) {
            return "";
        }
        int idx = fileName.lastIndexOf('.');
        return idx >= 0 ? fileName.substring(idx + 1).toLowerCase() : "";
    }

    private static String detectImageType(byte[] b) {
        if (b.length >= 3 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8 && (b[2] & 0xFF) == 0xFF) {
            return "jpg";
        }
        if (b.length >= 8 && (b[0] & 0xFF) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G') {
            return "png";
        }
        return null;
    }

    private PhotoVO toPhotoVO(Photo photo, LocalDateTime expiresAt) {
        int ttl = props.getAccessUrlTtlSeconds();
        return new PhotoVO(photo.getPhotoId(), photo.getOriginalKey(), photo.getThumbnailKey(),
                storage.signedUrl(photo.getOriginalKey(), ttl), storage.signedUrl(photo.getThumbnailKey(), ttl), expiresAt);
    }

    // ==================== （2）识别衣物属性 ====================

    @Override
    public RecognitionVO recognize(int photoId) {
        Photo photo = requireOwnedPhoto(photoId);
        if (photo.getPurpose() == null || photo.getPurpose() != Constants.PHOTO_PURPOSE_CLOTHING) {
            throw BizException.input("photoId", "仅衣物照片支持识别");
        }
        if (photo.getStatus() != null && photo.getStatus() == Constants.PHOTO_STATUS_CLEANING) {
            throw BizException.input("photoId", "照片已失效，请重新上传");
        }
        byte[] bytes = storage.get(photo.getOriginalKey());
        String contentType = photo.getOriginalKey() != null && photo.getOriginalKey().toLowerCase().endsWith(".png")
                ? "image/png" : "image/jpeg";
        String publicUrl = storage.publicUrl(photo.getOriginalKey(), 600);
        RecognitionClient.RecognitionResult result = recognitionClient.recognize(bytes, contentType, publicUrl);
        String requestId = "r-" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd")) + "-"
                + String.format("%04d", (int) (Math.random() * 10000));
        if (result == null || !result.recognized() || result.suggestions().isEmpty()) {
            return new RecognitionVO(requestId, false, List.of());
        }

        Map<Integer, TagOption> tags = tagMap();
        Map<String, TagOption> categoryByValue = new HashMap<>();
        Map<String, TagOption> subByValue = new HashMap<>();
        Map<String, TagOption> colorByValue = new HashMap<>();
        for (TagOption t : tags.values()) {
            if (t.getDimension() == Constants.DIM_CATEGORY) {
                categoryByValue.put(t.getValue(), t);
            } else if (t.getDimension() == Constants.DIM_SUBCATEGORY) {
                subByValue.put(t.getValue(), t);
            } else if (t.getDimension() == Constants.DIM_COLOR) {
                colorByValue.put(t.getValue(), t);
            }
        }
        Integer categoryTagId = null;
        String subValue = null;
        String colorValue = null;
        String seasonValue = null;
        float categoryConf = 0.75f, subConf = 0.75f, colorConf = 0.75f, seasonConf = 0.7f;
        for (RecognitionClient.Suggestion s : result.suggestions()) {
            Integer field = Constants.fieldCode(s.fieldName());
            if (field == null) {
                continue;
            }
            String value = s.suggestedValue() == null ? "" : s.suggestedValue().trim();
            switch (field) {
                case Constants.FIELD_CATEGORY -> {
                    TagOption t = categoryByValue.get(value);
                    if (t != null) {
                        categoryTagId = t.getTagId();
                        categoryConf = s.confidence();
                    }
                }
                case Constants.FIELD_SUBCATEGORY -> {
                    TagOption t = subByValue.get(value);
                    if (t != null) {
                        subValue = t.getValue();
                        subConf = s.confidence();
                    }
                }
                case Constants.FIELD_COLOR -> {
                    TagOption t = colorByValue.get(value);
                    if (t != null) {
                        colorValue = t.getValue();
                        colorConf = s.confidence();
                    }
                }
                case Constants.FIELD_SEASON -> {
                    String norm = normalizeSeasons(value);
                    if (!norm.isEmpty()) {
                        seasonValue = norm;
                        seasonConf = s.confidence();
                    }
                }
                default -> {
                }
            }
        }
        // 子类必须属于识别出的品类
        if (categoryTagId != null && subValue != null) {
            TagOption sub = subByValue.get(subValue);
            if (sub == null || !Objects.equals(sub.getParentId(), categoryTagId)) {
                subValue = null;
            }
        }

        List<SuggestionVO> suggestions = new ArrayList<>();
        List<RecognitionSuggestion> rows = new ArrayList<>();
        if (categoryTagId != null) {
            String v = tags.get(categoryTagId).getValue();
            suggestions.add(new SuggestionVO("品类", v, round2(categoryConf)));
            rows.add(suggestionRow(requestId, photoId, Constants.FIELD_CATEGORY, v, categoryConf));
        }
        if (subValue != null) {
            suggestions.add(new SuggestionVO("子类", subValue, round2(subConf)));
            rows.add(suggestionRow(requestId, photoId, Constants.FIELD_SUBCATEGORY, subValue, subConf));
        }
        if (colorValue != null) {
            suggestions.add(new SuggestionVO("颜色", colorValue, round2(colorConf)));
            rows.add(suggestionRow(requestId, photoId, Constants.FIELD_COLOR, colorValue, colorConf));
        }
        if (seasonValue != null) {
            suggestions.add(new SuggestionVO("季节", seasonValue, round2(seasonConf)));
            rows.add(suggestionRow(requestId, photoId, Constants.FIELD_SEASON, seasonValue, seasonConf));
        }
        if (suggestions.isEmpty()) {
            return new RecognitionVO(requestId, false, List.of());
        }
        for (RecognitionSuggestion row : rows) {
            suggestionMapper.insert(row);
        }
        return new RecognitionVO(requestId, true, suggestions);
    }

    private static float round2(float f) {
        return Math.round(Math.max(0f, Math.min(1f, f)) * 100f) / 100f;
    }

    private static String normalizeSeasons(String value) {
        StringBuilder sb = new StringBuilder();
        for (String name : Constants.SEASON_NAMES) {
            if (value.contains(name)) {
                sb.append(name);
            }
        }
        return sb.toString();
    }

    private static RecognitionSuggestion suggestionRow(String requestId, int photoId, int field, String value, float conf) {
        RecognitionSuggestion row = new RecognitionSuggestion();
        row.setRequestId(requestId);
        row.setPhotoId(photoId);
        row.setItemId(null);
        row.setFieldName(field);
        row.setSuggestedValue(value);
        row.setConfidence(round2(conf));
        row.setRecognized(1);
        row.setStatus(1);
        return row;
    }

    // ==================== （3）衣物列表 ====================

    @Override
    public ListVO listItems(FilterDTO filters) {
        FilterDTO f = filters == null ? new FilterDTO() : filters;
        int userId = uid();
        int page = f.getPage() == null || f.getPage() < 1 ? 1 : f.getPage();
        int size = f.getSize() == null || f.getSize() < 1 ? 20 : Math.min(f.getSize(), 100);
        int status = parseStatus(f.getStatus());
        Map<Integer, TagOption> tags = tagMap();
        int total = countNormal(userId);

        LambdaQueryWrapper<ClothingItem> wrapper = Wrappers.<ClothingItem>lambdaQuery()
                .eq(ClothingItem::getOwnerId, userId).eq(ClothingItem::getStatus, status);
        boolean empty = false;
        if (notBlank(f.getCategory())) {
            Integer catId = tagIdByValue(tags, Constants.DIM_CATEGORY, f.getCategory().trim());
            if (catId == null) {
                empty = true;
            } else {
                wrapper.eq(ClothingItem::getCategory, catId);
            }
        }
        if (notBlank(f.getColor())) {
            Integer colorId = tagIdByValue(tags, Constants.DIM_COLOR, f.getColor().trim());
            if (colorId == null) {
                empty = true;
            } else {
                wrapper.eq(ClothingItem::getPrimaryColor, colorId);
            }
        }
        if (notBlank(f.getSeason())) {
            int bit = Constants.seasonBit(f.getSeason().trim());
            if (bit == 0) {
                throw BizException.input("season", "适用季节取值不合法");
            }
            wrapper.apply("season_mask & {0} <> 0", bit);
        }
        if (notBlank(f.getKeyword())) {
            String kw = f.getKeyword().trim();
            List<Integer> ids = new ArrayList<>();
            for (TagOption t : tags.values()) {
                if (t.getValue() != null && t.getValue().contains(kw)) {
                    ids.add(t.getTagId());
                }
            }
            if (ids.isEmpty()) {
                empty = true;
            } else {
                wrapper.and(w -> w.in(ClothingItem::getCategory, ids).or().in(ClothingItem::getSubcategory, ids)
                        .or().in(ClothingItem::getPrimaryColor, ids));
            }
        }
        if (empty) {
            return new ListVO(List.of(), total, 0, page, size);
        }
        Long matched = clothingItemMapper.selectCount(wrapper);
        List<ClothingItem> rows = clothingItemMapper.selectList(wrapper
                .orderByDesc(ClothingItem::getUpdatedAt).orderByDesc(ClothingItem::getItemId)
                .last("LIMIT " + size + " OFFSET " + ((long) (page - 1) * size)));
        Map<Integer, Photo> photos = new HashMap<>();
        for (ClothingItem item : rows) {
            if (item.getPhotoId() != null) {
                Photo p = photoMapper.selectById(item.getPhotoId());
                if (p != null) {
                    photos.put(p.getPhotoId(), p);
                }
            }
        }
        List<ListItemVO> items = new ArrayList<>();
        for (ClothingItem item : rows) {
            String photoUrl = null;
            if (item.getPhotoId() != null && photos.containsKey(item.getPhotoId())) {
                photoUrl = storage.signedUrl(photos.get(item.getPhotoId()).getThumbnailKey(), props.getAccessUrlTtlSeconds());
            }
            items.add(new ListItemVO(item.getItemId(), photoUrl, tagValue(tags, item.getCategory()),
                    tagValue(tags, item.getSubcategory()), tagValue(tags, item.getPrimaryColor()),
                    Constants.seasonsOf(item.getSeasonMask() == null ? 0 : item.getSeasonMask()), item.getUpdatedAt()));
        }
        return new ListVO(items, total, matched == null ? 0 : matched.intValue(), page, size);
    }

    private static int parseStatus(String status) {
        if (!notBlank(status)) {
            return Constants.ITEM_STATUS_NORMAL;
        }
        return switch (status.trim()) {
            case "正常" -> Constants.ITEM_STATUS_NORMAL;
            case "待删除" -> Constants.ITEM_STATUS_DELETING;
            case "已删除" -> Constants.ITEM_STATUS_DELETED;
            default -> throw BizException.input("status", "衣物状态取值不合法");
        };
    }

    // ==================== （4）衣物详情 ====================

    @Override
    public ItemDetailVO getItemDetail(int itemId) {
        ClothingItem item = requireOwnedItem(itemId);
        return toDetailVO(item, tagMap());
    }

    private ItemDetailVO toDetailVO(ClothingItem item, Map<Integer, TagOption> tags) {
        String photoUrl = null;
        String thumbnailUrl = null;
        if (item.getPhotoId() != null) {
            Photo photo = photoMapper.selectById(item.getPhotoId());
            if (photo != null) {
                photoUrl = storage.signedUrl(photo.getOriginalKey(), props.getAccessUrlTtlSeconds());
                thumbnailUrl = storage.signedUrl(photo.getThumbnailKey(), props.getAccessUrlTtlSeconds());
            }
        }
        return new ItemDetailVO(item.getItemId(), photoUrl, thumbnailUrl, tagValue(tags, item.getCategory()),
                tagValue(tags, item.getSubcategory()), tagValue(tags, item.getPrimaryColor()),
                Constants.seasonsOf(item.getSeasonMask() == null ? 0 : item.getSeasonMask()),
                Constants.ITEM_STATUS_NAMES.getOrDefault(item.getStatus(), ""), item.getUpdatedAt());
    }

    // ==================== （5）新增衣物 ====================

    @Override
    @Transactional
    public int createItem(ClothingItem item) {
        int userId = uid();
        int[] tagIds = validateAndResolve(item);
        Photo photo = null;
        if (item.getPhotoId() != null) {
            photo = photoMapper.selectById(item.getPhotoId());
            if (photo == null || !Objects.equals(photo.getOwnerId(), userId)) {
                throw BizException.forbidden();
            }
            if (photo.getPurpose() == null || photo.getPurpose() != Constants.PHOTO_PURPOSE_CLOTHING) {
                throw BizException.input("photoId", "仅衣物照片可关联衣物");
            }
            if (photo.getStatus() != null && photo.getStatus() == Constants.PHOTO_STATUS_CLEANING) {
                throw BizException.input("photoId", "照片已失效，请重新上传");
            }
            if (photo.getItemId() != null) {
                throw BizException.input("photoId", "该照片已绑定其他衣物");
            }
        }
        LocalDateTime now = LocalDateTime.now().withNano(0);
        item.setItemId(null);
        item.setOwnerId(userId);
        item.setCategory(tagIds[0]);
        item.setSubcategory(tagIds[1]);
        item.setPrimaryColor(tagIds[2]);
        item.setSeasonMask(tagIds[3]);
        item.setStatus(Constants.ITEM_STATUS_NORMAL);
        item.setUpdatedAt(now);
        item.setDeletedAt(null);
        clothingItemMapper.insert(item);

        if (photo != null) {
            photo.setItemId(item.getItemId());
            photo.setStatus(Constants.PHOTO_STATUS_SAVED);
            photoMapper.updateById(photo);
        }
        Wardrobe wardrobe = ensureWardrobe(userId);
        wardrobe.setInitialized(1);
        wardrobe.setLastEntryCount((wardrobe.getLastEntryCount() == null ? 0 : wardrobe.getLastEntryCount()) + 1);
        wardrobeMapper.updateById(wardrobe);

        if (notBlank(item.getRequestId()) && photo != null) {
            syncSuggestionsOnCreate(item, userId);
        }
        return item.getItemId();
    }

    private void syncSuggestionsOnCreate(ClothingItem item, int userId) {
        List<RecognitionSuggestion> rows = suggestionMapper.selectList(Wrappers.<RecognitionSuggestion>lambdaQuery()
                .eq(RecognitionSuggestion::getRequestId, item.getRequestId())
                .eq(RecognitionSuggestion::getPhotoId, item.getPhotoId())
                .isNull(RecognitionSuggestion::getItemId));
        for (RecognitionSuggestion row : rows) {
            row.setItemId(item.getItemId());
            row.setStatus(matchesFinalValue(row, item, userId) ? 2 : 3);
            suggestionMapper.updateById(row);
        }
    }

    private boolean matchesFinalValue(RecognitionSuggestion row, ClothingItem item, int userId) {
        int field = row.getFieldName() == null ? 0 : row.getFieldName();
        return switch (field) {
            case Constants.FIELD_CATEGORY -> Objects.equals(tagValue(tagMap(), item.getCategory()), row.getSuggestedValue());
            case Constants.FIELD_SUBCATEGORY -> Objects.equals(tagValue(tagMap(), item.getSubcategory()), row.getSuggestedValue());
            case Constants.FIELD_COLOR -> Objects.equals(tagValue(tagMap(), item.getPrimaryColor()), row.getSuggestedValue());
            case Constants.FIELD_SEASON -> Objects.equals(String.join("", Constants.seasonsOf(
                    item.getSeasonMask() == null ? 0 : item.getSeasonMask())), row.getSuggestedValue());
            default -> false;
        };
    }

    // ==================== （6）修改衣物 ====================

    @Override
    @Transactional
    public int updateItem(ClothingItem item) {
        if (item == null || item.getItemId() == null) {
            throw BizException.input("itemId", "衣物编号不能为空");
        }
        int userId = uid();
        ClothingItem existing = requireOwnedItem(item.getItemId());
        if (existing.getStatus() == null || existing.getStatus() != Constants.ITEM_STATUS_NORMAL) {
            throw BizException.input("itemId", "该衣物当前状态不可修改");
        }
        int[] tagIds = validateAndResolve(item);
        if (item.getUpdatedAt() == null) {
            throw BizException.input("updatedAt", "缺少更新时间");
        }
        if (!existing.getUpdatedAt().withNano(0).equals(item.getUpdatedAt().withNano(0))) {
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("latest", toDetailVO(existing, tagMap()));
            throw new BizException(ErrorCode.VERSION_CONFLICT, ErrorCode.VERSION_CONFLICT_MSG, data);
        }
        LocalDateTime now = LocalDateTime.now().withNano(0);
        if (!now.isAfter(existing.getUpdatedAt())) {
            now = existing.getUpdatedAt().withNano(0).plusSeconds(1);
        }
        ClothingItem update = new ClothingItem();
        update.setCategory(tagIds[0]);
        update.setSubcategory(tagIds[1]);
        update.setPrimaryColor(tagIds[2]);
        update.setSeasonMask(tagIds[3]);
        update.setUpdatedAt(now);
        int rows = clothingItemMapper.update(update, Wrappers.<ClothingItem>lambdaUpdate()
                .eq(ClothingItem::getItemId, existing.getItemId())
                .eq(ClothingItem::getOwnerId, userId)
                .eq(ClothingItem::getStatus, Constants.ITEM_STATUS_NORMAL)
                .eq(ClothingItem::getUpdatedAt, existing.getUpdatedAt()));
        if (rows == 0) {
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("latest", toDetailVO(requireOwnedItem(existing.getItemId()), tagMap()));
            throw new BizException(ErrorCode.VERSION_CONFLICT, ErrorCode.VERSION_CONFLICT_MSG, data);
        }
        // 同步识别建议的采纳状态
        List<RecognitionSuggestion> rows2 = suggestionMapper.selectList(Wrappers.<RecognitionSuggestion>lambdaQuery()
                .eq(RecognitionSuggestion::getItemId, existing.getItemId()));
        for (RecognitionSuggestion row : rows2) {
            int newStatus = matchesFinalValue(row, update, userId) ? 2 : 3;
            if (!Objects.equals(row.getStatus(), newStatus)) {
                row.setStatus(newStatus);
                suggestionMapper.updateById(row);
            }
        }
        return rows;
    }

    // ==================== （7）删除衣物 ====================

    @Override
    @Transactional
    public DeleteResultVO deleteItem(int itemId) {
        int userId = uid();
        ClothingItem item = requireOwnedItem(itemId);
        if (item.getStatus() != null && item.getStatus() == Constants.ITEM_STATUS_DELETED) {
            throw BizException.input("itemId", "该衣物已删除");
        }
        LocalDateTime now = LocalDateTime.now().withNano(0);
        if (item.getStatus() == null || item.getStatus() != Constants.ITEM_STATUS_DELETING) {
            item.setStatus(Constants.ITEM_STATUS_DELETING);
            item.setDeletedAt(now);
            clothingItemMapper.updateById(item);
        } else if (item.getDeletedAt() == null) {
            item.setDeletedAt(now);
            clothingItemMapper.updateById(item);
        }
        boolean referenced = safeReference(itemId);
        return new DeleteResultVO(itemId, "待删除", item.getDeletedAt(),
                item.getDeletedAt().plusSeconds(Constants.UNDO_SECONDS), referenced, countNormal(userId));
    }

    // ==================== （8）撤销删除 ====================

    @Override
    @Transactional
    public int restoreItem(int itemId) {
        int userId = uid();
        ClothingItem item = requireOwnedItem(itemId);
        if (item.getStatus() == null || item.getStatus() != Constants.ITEM_STATUS_DELETING) {
            if (item.getStatus() != null && item.getStatus() == Constants.ITEM_STATUS_DELETED) {
                throw BizException.input("itemId", "该衣物已删除，无法恢复");
            }
            return 0;
        }
        LocalDateTime deadline = (item.getDeletedAt() == null ? LocalDateTime.now() : item.getDeletedAt())
                .plusSeconds(Constants.UNDO_SECONDS);
        if (LocalDateTime.now().isAfter(deadline)) {
            throw new BizException(ErrorCode.UNDO_EXPIRED, ErrorCode.UNDO_EXPIRED_MSG,
                    Map.of("itemId", itemId, "undoDeadline", deadline));
        }
        item.setStatus(Constants.ITEM_STATUS_NORMAL);
        item.setDeletedAt(null);
        return clothingItemMapper.update(item, Wrappers.<ClothingItem>lambdaUpdate()
                .eq(ClothingItem::getItemId, itemId).eq(ClothingItem::getOwnerId, userId)
                .eq(ClothingItem::getStatus, Constants.ITEM_STATUS_DELETING));
    }

    // ==================== （9）批量删除 ====================

    @Override
    @Transactional
    public BatchDeleteVO batchDelete(List<Integer> itemIds) {
        List<Integer> ids = normalizeIds(itemIds, true);
        int userId = uid();
        LocalDateTime now = LocalDateTime.now().withNano(0);
        List<BatchDeletedVO> deleted = new ArrayList<>();
        List<BatchFailedVO> failed = new ArrayList<>();
        for (Integer id : ids) {
            ClothingItem item = clothingItemMapper.selectById(id);
            if (item == null || !Objects.equals(item.getOwnerId(), userId)) {
                failed.add(new BatchFailedVO(id, "衣物不存在"));
                continue;
            }
            if (item.getStatus() != null && item.getStatus() == Constants.ITEM_STATUS_DELETED) {
                failed.add(new BatchFailedVO(id, "该衣物已删除"));
                continue;
            }
            if (item.getStatus() != null && item.getStatus() == Constants.ITEM_STATUS_DELETING) {
                failed.add(new BatchFailedVO(id, "该衣物已在待删除状态"));
                continue;
            }
            item.setStatus(Constants.ITEM_STATUS_DELETING);
            item.setDeletedAt(now);
            clothingItemMapper.updateById(item);
            deleted.add(new BatchDeletedVO(id, safeReference(id)));
        }
        return new BatchDeleteVO(deleted, failed, now.plusSeconds(Constants.UNDO_SECONDS), countNormal(userId),
                ErrorCode.BATCH_LIMIT);
    }

    // ==================== （10）批量撤销 ====================

    @Override
    public int batchRestore(List<Integer> itemIds) {
        return batchRestoreResult(itemIds).restored().size();
    }

    @Override
    @Transactional
    public BatchRestoreVO batchRestoreResult(List<Integer> itemIds) {
        List<Integer> ids = normalizeIds(itemIds, true);
        int userId = uid();
        LocalDateTime now = LocalDateTime.now();
        List<Integer> restored = new ArrayList<>();
        List<BatchFailedVO> failed = new ArrayList<>();
        for (Integer id : ids) {
            ClothingItem item = clothingItemMapper.selectById(id);
            if (item == null || !Objects.equals(item.getOwnerId(), userId)) {
                failed.add(new BatchFailedVO(id, "衣物不存在"));
                continue;
            }
            if (item.getStatus() == null || item.getStatus() == Constants.ITEM_STATUS_NORMAL) {
                failed.add(new BatchFailedVO(id, "该衣物未删除"));
                continue;
            }
            if (item.getStatus() == Constants.ITEM_STATUS_DELETED) {
                failed.add(new BatchFailedVO(id, "该衣物已删除"));
                continue;
            }
            LocalDateTime deadline = (item.getDeletedAt() == null ? now : item.getDeletedAt()).plusSeconds(Constants.UNDO_SECONDS);
            if (now.isAfter(deadline)) {
                failed.add(new BatchFailedVO(id, "已超过撤销时间"));
                continue;
            }
            item.setStatus(Constants.ITEM_STATUS_NORMAL);
            item.setDeletedAt(null);
            int rows = clothingItemMapper.update(item, Wrappers.<ClothingItem>lambdaUpdate()
                    .eq(ClothingItem::getItemId, id).eq(ClothingItem::getOwnerId, userId)
                    .eq(ClothingItem::getStatus, Constants.ITEM_STATUS_DELETING));
            if (rows > 0) {
                restored.add(id);
            } else {
                failed.add(new BatchFailedVO(id, "撤销失败，请重试"));
            }
        }
        return new BatchRestoreVO(restored, failed, countNormal(userId));
    }

    private List<Integer> normalizeIds(List<Integer> itemIds, boolean enforceLimit) {
        if (itemIds == null || itemIds.isEmpty()) {
            throw BizException.input("itemIds", "请选择衣物");
        }
        LinkedHashSet<Integer> set = new LinkedHashSet<>();
        for (Integer id : itemIds) {
            if (id != null) {
                set.add(id);
            }
        }
        if (set.isEmpty()) {
            throw BizException.input("itemIds", "请选择衣物");
        }
        if (enforceLimit && set.size() > ErrorCode.BATCH_LIMIT) {
            throw new BizException(ErrorCode.BATCH_LIMIT_EXCEEDED,
                    "单次批量操作不能超过 " + ErrorCode.BATCH_LIMIT + " 件", Map.of("limit", ErrorCode.BATCH_LIMIT));
        }
        return new ArrayList<>(set);
    }

    // ==================== （11）衣橱统计 ====================

    @Override
    public WardrobeSummaryVO getSummary() {
        int userId = uid();
        Wardrobe wardrobe = ensureWardrobe(userId);
        List<ClothingItem> items = clothingItemMapper.selectList(Wrappers.<ClothingItem>lambdaQuery()
                .eq(ClothingItem::getOwnerId, userId).eq(ClothingItem::getStatus, Constants.ITEM_STATUS_NORMAL));
        Map<Integer, TagOption> tags = tagMap();
        Map<Integer, Integer> counts = new LinkedHashMap<>();
        for (ClothingItem item : items) {
            counts.merge(item.getCategory(), 1, Integer::sum);
        }
        List<CategoryCountVO> byCategory = new ArrayList<>();
        counts.entrySet().stream()
                .sorted(Comparator.<Map.Entry<Integer, Integer>>comparingInt(e -> -e.getValue())
                        .thenComparingInt(Map.Entry::getKey))
                .forEach(e -> byCategory.add(new CategoryCountVO(tagValue(tags, e.getKey()), e.getValue())));
        return new WardrobeSummaryVO(items.size(), byCategory,
                wardrobe.getLastEntryCount() == null ? 0 : wardrobe.getLastEntryCount());
    }

    // ==================== （12）标签字典 ====================

    @Override
    public List<TagVO> listTagOptions(int dimension) {
        if (dimension != 0 && !Constants.DIM_NAMES.containsKey(dimension)) {
            throw BizException.input("dimension", "标签维度不合法");
        }
        List<TagOption> all = tagOptionMapper.selectList(Wrappers.<TagOption>lambdaQuery()
                .orderByAsc(TagOption::getDimension).orderByAsc(TagOption::getTagId));
        List<TagVO> result = new ArrayList<>();
        for (TagOption t : all) {
            if (dimension != 0 && t.getDimension() != dimension) {
                continue;
            }
            result.add(new TagVO(t.getTagId(), t.getValue(), t.getParentId(), Constants.DIM_NAMES.get(t.getDimension())));
        }
        return result;
    }

    // ==================== （13）删除预览 ====================

    @Override
    public DeletePreviewVO getDeletePreview(List<Integer> itemIds) {
        List<Integer> ids = normalizeIds(itemIds, true);
        int userId = uid();
        List<PreviewItemVO> items = new ArrayList<>();
        List<ReferencedVO> referenced = new ArrayList<>();
        int ttl = props.getAccessUrlTtlSeconds();
        for (Integer id : ids) {
            ClothingItem item = clothingItemMapper.selectById(id);
            if (item == null || !Objects.equals(item.getOwnerId(), userId)) {
                continue;
            }
            if (item.getStatus() != null && item.getStatus() == Constants.ITEM_STATUS_DELETED) {
                continue;
            }
            String thumb = null;
            if (item.getPhotoId() != null) {
                Photo photo = photoMapper.selectById(item.getPhotoId());
                if (photo != null) {
                    thumb = storage.signedUrl(photo.getThumbnailKey(), ttl);
                }
            }
            items.add(new PreviewItemVO(id, thumb));
            if (safeReference(id)) {
                referenced.add(new ReferencedVO(id, "在最近一次推荐结果中"));
            }
        }
        return new DeletePreviewVO(items.size(), items, referenced);
    }

    // ==================== （14）衣物可用性 ====================

    @Override
    public AvailableVO checkAvailable(List<Integer> itemIds) {
        List<Integer> ids = itemIds == null ? List.of() : itemIds;
        int userId = uid();
        List<Integer> available = new ArrayList<>();
        List<Integer> unavailable = new ArrayList<>();
        for (Integer id : new LinkedHashSet<>(ids)) {
            if (id == null) {
                continue;
            }
            ClothingItem item = clothingItemMapper.selectById(id);
            if (item != null && Objects.equals(item.getOwnerId(), userId) && item.getStatus() != null
                    && item.getStatus() == Constants.ITEM_STATUS_NORMAL) {
                available.add(id);
            } else {
                unavailable.add(id);
            }
        }
        return new AvailableVO(available, unavailable);
    }

    // ==================== （15）照片临时访问地址 ====================

    @Override
    public AccessVO getPhotoAccess(int photoId, String purpose) {
        Photo photo = requireOwnedPhoto(photoId);
        Integer purposeCode = Constants.purposeCode(purpose);
        if (purposeCode == null) {
            throw BizException.input("purpose", "照片用途不合法");
        }
        if (photo.getPurpose() == null || !photo.getPurpose().equals(purposeCode)) {
            throw BizException.input("purpose", "照片用途不匹配");
        }
        if (photo.getStatus() != null && photo.getStatus() == Constants.PHOTO_STATUS_CLEANING) {
            throw BizException.input("photoId", "照片已失效");
        }
        return new AccessVO(storage.signedUrl(photo.getOriginalKey(), props.getAccessUrlTtlSeconds()));
    }

    // ==================== （16）登记试穿结果照片 ====================

    @Override
    @Transactional
    public PhotoVO registerResult(String requestId, String tempKey) {
        if (!notBlank(tempKey)) {
            throw BizException.input("tempKey", "结果临时键不能为空");
        }
        int userId = uid();
        Photo existing = photoMapper.selectOne(Wrappers.<Photo>lambdaQuery()
                .eq(Photo::getOwnerId, userId).eq(Photo::getPurpose, Constants.PHOTO_PURPOSE_TRYON)
                .eq(Photo::getOriginalKey, tempKey).last("LIMIT 1"));
        if (existing != null) {
            return toPhotoVO(existing, LocalDateTime.now().plusSeconds(props.getAccessUrlTtlSeconds()));
        }
        LocalDateTime now = LocalDateTime.now().withNano(0);
        Photo photo = new Photo();
        photo.setOwnerId(userId);
        photo.setPurpose(Constants.PHOTO_PURPOSE_TRYON);
        photo.setItemId(null);
        photo.setOriginalKey(tempKey);
        photo.setThumbnailKey(tempKey);
        photo.setStatus(Constants.PHOTO_STATUS_SAVED);
        photo.setCreatedAt(now);
        photoMapper.insert(photo);
        return toPhotoVO(photo, now.plusSeconds(props.getAccessUrlTtlSeconds()));
    }

    // ==================== （17）释放照片引用 ====================

    @Override
    @Transactional
    public boolean releasePhoto(int photoId, String ref) {
        Photo photo = requireOwnedPhoto(photoId);
        if (photo.getStatus() != null && photo.getStatus() == Constants.PHOTO_STATUS_CLEANING) {
            return true;
        }
        if (photo.getItemId() != null) {
            return false;
        }
        Integer ignoreProfileId = null;
        Integer ignoreRecordId = null;
        if (ref != null && ref.startsWith("profile:")) {
            String[] parts = ref.split(":");
            if (parts.length >= 2) {
                try {
                    ignoreProfileId = Integer.parseInt(parts[1]);
                } catch (NumberFormatException ignored) {
                }
            }
        } else if (ref != null && ref.startsWith("record:")) {
            String[] parts = ref.split(":");
            if (parts.length >= 2) {
                try {
                    ignoreRecordId = Integer.parseInt(parts[1]);
                } catch (NumberFormatException ignored) {
                }
            }
        }
        Long profileRefs = profileCount(photoId, ignoreProfileId);
        Long recordRefs = recordCount(photoId, ignoreRecordId);
        Long avatarRefs = userAvatarCount(photoId);
        boolean stillReferenced = (profileRefs != null && profileRefs > 0) || (recordRefs != null && recordRefs > 0)
                || (avatarRefs != null && avatarRefs > 0);
        if (stillReferenced) {
            return false;
        }
        photo.setStatus(Constants.PHOTO_STATUS_CLEANING);
        photoMapper.updateById(photo);
        return true;
    }

    private Long profileCount(int photoId, Integer ignoreProfileId) {
        var wrapper = Wrappers.<BodyProfile>lambdaQuery().eq(BodyProfile::getPhotoId, photoId);
        if (ignoreProfileId != null) {
            wrapper.ne(BodyProfile::getProfileId, ignoreProfileId);
        }
        return bodyProfileMapper.selectCount(wrapper);
    }

    private Long recordCount(int photoId, Integer ignoreRecordId) {
        var wrapper = Wrappers.<TryOnRecord>lambdaQuery().eq(TryOnRecord::getResultPhotoId, photoId);
        if (ignoreRecordId != null) {
            wrapper.ne(TryOnRecord::getRecordId, ignoreRecordId);
        }
        return tryOnRecordMapper.selectCount(wrapper);
    }

    private Long userAvatarCount(int photoId) {
        return userMapper.selectCount(Wrappers.<User>lambdaQuery().eq(User::getAvatarPhotoId, photoId));
    }

    @Override
    public AccessVO getItemPhotoAccess(int itemId) {
        ClothingItem item = requireOwnedItem(itemId);
        if (item.getStatus() == null || item.getStatus() != Constants.ITEM_STATUS_NORMAL) {
            throw BizException.input("itemId", "衣物已不可用");
        }
        if (item.getPhotoId() == null) {
            throw BizException.input("itemId", "衣物缺少照片");
        }
        Photo photo = photoMapper.selectById(item.getPhotoId());
        if (photo == null) {
            throw BizException.input("itemId", "衣物照片不存在");
        }
        return new AccessVO(storage.signedUrl(photo.getOriginalKey(), props.getAccessUrlTtlSeconds()));
    }

    // ==================== 内部辅助 ====================

    private Wardrobe ensureWardrobe(int userId) {
        Wardrobe wardrobe = wardrobeMapper.selectById(userId);
        if (wardrobe == null) {
            wardrobe = new Wardrobe();
            wardrobe.setOwnerId(userId);
            wardrobe.setInitialized(0);
            wardrobe.setGuideDismissed(0);
            wardrobe.setLastEntryCount(0);
            wardrobeMapper.insert(wardrobe);
        }
        return wardrobe;
    }

    private int countNormal(int userId) {
        Long c = clothingItemMapper.selectCount(Wrappers.<ClothingItem>lambdaQuery()
                .eq(ClothingItem::getOwnerId, userId).eq(ClothingItem::getStatus, Constants.ITEM_STATUS_NORMAL));
        return c == null ? 0 : c.intValue();
    }

    private ClothingItem requireOwnedItem(int itemId) {
        ClothingItem item = clothingItemMapper.selectById(itemId);
        if (item == null) {
            throw BizException.notFound("衣物不存在");
        }
        if (!Objects.equals(item.getOwnerId(), uid())) {
            throw BizException.forbidden();
        }
        return item;
    }

    private Photo requireOwnedPhoto(int photoId) {
        Photo photo = photoMapper.selectById(photoId);
        if (photo == null) {
            throw BizException.notFound("照片不存在");
        }
        if (!Objects.equals(photo.getOwnerId(), uid())) {
            throw BizException.forbidden();
        }
        return photo;
    }

    private Map<Integer, TagOption> tagMap() {
        Map<Integer, TagOption> map = new HashMap<>();
        for (TagOption t : tagOptionMapper.selectList(null)) {
            map.put(t.getTagId(), t);
        }
        return map;
    }

    private static String tagValue(Map<Integer, TagOption> tags, Integer tagId) {
        TagOption t = tagId == null ? null : tags.get(tagId);
        return t == null ? null : t.getValue();
    }

    private static Integer tagIdByValue(Map<Integer, TagOption> tags, int dimension, String value) {
        for (TagOption t : tags.values()) {
            if (t.getDimension() == dimension && value.equals(t.getValue())) {
                return t.getTagId();
            }
        }
        return null;
    }

    /**
     * 校验必填项、标签字典、子类与品类匹配、季节非空，返回 [categoryId, subcategoryId, colorId, seasonMask]。
     */
    private int[] validateAndResolve(ClothingItem item) {
        if (item == null) {
            throw BizException.input("body", "请求内容不能为空");
        }
        Map<Integer, TagOption> tags = tagMap();
        if (!notBlank(item.getCategoryName())) {
            throw BizException.input("category", "请选择品类");
        }
        Integer categoryId = tagIdByValue(tags, Constants.DIM_CATEGORY, item.getCategoryName().trim());
        if (categoryId == null) {
            throw BizException.input("category", "品类取值不合法");
        }
        if (!notBlank(item.getSubcategoryName())) {
            throw BizException.input("subcategory", "请选择子类");
        }
        Integer subId = tagIdByValue(tags, Constants.DIM_SUBCATEGORY, item.getSubcategoryName().trim());
        if (subId == null) {
            throw BizException.input("subcategory", "子类取值不合法");
        }
        if (!Objects.equals(tags.get(subId).getParentId(), categoryId)) {
            throw new BizException(ErrorCode.SUBCATEGORY_MISMATCH, "子类与品类不匹配", ErrorCode.field("subcategory"));
        }
        if (!notBlank(item.getPrimaryColorName())) {
            throw BizException.input("primaryColor", "请选择主色");
        }
        Integer colorId = tagIdByValue(tags, Constants.DIM_COLOR, item.getPrimaryColorName().trim());
        if (colorId == null) {
            throw BizException.input("primaryColor", "主色取值不合法");
        }
        if (item.getSeasons() == null || item.getSeasons().isEmpty()) {
            throw BizException.input("seasons", "请至少选择一个适用季节");
        }
        int mask = 0;
        for (String s : item.getSeasons()) {
            int bit = s == null ? 0 : Constants.seasonBit(s.trim());
            if (bit == 0) {
                throw BizException.input("seasons", "适用季节取值不合法");
            }
            mask |= bit;
        }
        if (mask == 0) {
            throw BizException.input("seasons", "请至少选择一个适用季节");
        }
        return new int[]{categoryId, subId, colorId, mask};
    }

    private boolean safeReference(int itemId) {
        try {
            var ref = recommendClient.getItemReference(itemId);
            return ref != null && Boolean.TRUE.equals(ref.referenced());
        } catch (Exception e) {
            log.warn("查询衣物引用失败 itemId={}: {}", itemId, e.getMessage());
            return false;
        }
    }

    private static boolean notBlank(String s) {
        return s != null && !s.isBlank();
    }
}
