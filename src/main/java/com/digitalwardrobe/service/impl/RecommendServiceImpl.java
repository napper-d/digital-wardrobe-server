package com.digitalwardrobe.service.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.digitalwardrobe.common.BizException;
import com.digitalwardrobe.common.Constants;
import com.digitalwardrobe.common.ErrorCode;
import com.digitalwardrobe.common.JsonUtil;
import com.digitalwardrobe.common.UserContextHolder;
import com.digitalwardrobe.config.AppProperties;
import com.digitalwardrobe.dto.RecommendDtos.ActiveRuleVO;
import com.digitalwardrobe.dto.RecommendDtos.AdoptRequest;
import com.digitalwardrobe.dto.RecommendDtos.AdoptVO;
import com.digitalwardrobe.dto.RecommendDtos.ConfirmDisplayVO;
import com.digitalwardrobe.dto.RecommendDtos.CurrentRequest;
import com.digitalwardrobe.dto.RecommendDtos.CurrentResultVO;
import com.digitalwardrobe.dto.RecommendDtos.DailyStatVO;
import com.digitalwardrobe.dto.RecommendDtos.ExcludeRequest;
import com.digitalwardrobe.dto.RecommendDtos.GenerateRequest;
import com.digitalwardrobe.dto.RecommendDtos.ItemReferenceVO;
import com.digitalwardrobe.dto.RecommendDtos.NextRequest;
import com.digitalwardrobe.dto.RecommendDtos.OccasionStatVO;
import com.digitalwardrobe.dto.RecommendDtos.RecItemVO;
import com.digitalwardrobe.dto.RecommendDtos.RecommendItemsVO;
import com.digitalwardrobe.dto.RecommendDtos.RecommendationVO;
import com.digitalwardrobe.dto.RecommendDtos.RejectRequest;
import com.digitalwardrobe.dto.RecommendDtos.ReplaceApplyVO;
import com.digitalwardrobe.dto.RecommendDtos.ReplaceListVO;
import com.digitalwardrobe.dto.RecommendDtos.ReplaceRequest;
import com.digitalwardrobe.dto.RecommendDtos.RevokeRequest;
import com.digitalwardrobe.dto.RecommendDtos.RevokeVO;
import com.digitalwardrobe.dto.RecommendDtos.RuleVO;
import com.digitalwardrobe.dto.RecommendDtos.StatRowItemVO;
import com.digitalwardrobe.dto.RecommendDtos.StatRowVO;
import com.digitalwardrobe.dto.RecommendDtos.StatsDetailVO;
import com.digitalwardrobe.dto.RecommendDtos.StatsFiltersVO;
import com.digitalwardrobe.dto.RecommendDtos.StatsQuery;
import com.digitalwardrobe.dto.RecommendDtos.StatsSummaryVO;
import com.digitalwardrobe.dto.RecommendDtos.WeatherInput;
import com.digitalwardrobe.dto.RecommendDtos.WeatherVO;
import com.digitalwardrobe.dto.UserDtos.PreferenceVO;
import com.digitalwardrobe.entity.City;
import com.digitalwardrobe.entity.ClothingItem;
import com.digitalwardrobe.entity.FeedbackRule;
import com.digitalwardrobe.entity.Photo;
import com.digitalwardrobe.entity.Recommendation;
import com.digitalwardrobe.entity.RecommendationItem;
import com.digitalwardrobe.entity.TagOption;
import com.digitalwardrobe.entity.Weather;
import com.digitalwardrobe.external.QWeatherClient;
import com.digitalwardrobe.mapper.CityMapper;
import com.digitalwardrobe.mapper.ClothingItemMapper;
import com.digitalwardrobe.mapper.FeedbackRuleMapper;
import com.digitalwardrobe.mapper.PhotoMapper;
import com.digitalwardrobe.mapper.RecommendationMapper;
import com.digitalwardrobe.mapper.TagOptionMapper;
import com.digitalwardrobe.mapper.WeatherMapper;
import com.digitalwardrobe.service.RecommendService;
import com.digitalwardrobe.storage.ObjectStorage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 搭配推荐子系统业务实现（对应详细设计 4.3.7 RecommendServiceImpl）。
 * <p>
 * 规则推荐引擎：按天气（气温分档、季节、天气现象）、场合、有效反馈规则，从本人可用衣物中枚举
 * “上装 + 裤装/裙装 + 鞋履”或“连体装 + 鞋履”（低温时加外套）的完整组合，按匹配度与色彩协调度打分选出最优组合。
 */
@Service
public class RecommendServiceImpl implements RecommendService {
    private static final Logger log = LoggerFactory.getLogger(RecommendServiceImpl.class);
    private static final ZoneId CN = ZoneId.of("Asia/Shanghai");
    private static final List<String> OCCASION_ORDER = List.of("日常", "通勤", "运动", "正式");
    private static final Set<String> OCCASIONS = Set.copyOf(OCCASION_ORDER);
    private static final String TYPE_REJECT = "整套拒绝";
    private static final String TYPE_EXCLUDE = "单件排除";
    private static final String ROLE_ORIGINAL = "ORIGINAL";
    private static final String ROLE_CURRENT = "CURRENT";
    private static final String ROLE_ADOPTED = "ADOPTED";
    private static final String STATUS_DISPLAYED = "已展示";
    private static final String STATUS_ADOPTED = "已采用";
    private static final String STATUS_INVALID = "已失效";
    private static final Set<String> NEUTRAL_COLORS = Set.of("黑色", "白色", "米色", "浅米色", "灰色", "卡其色", "藏青");
    private static final Set<String> SATURATED_COLORS = Set.of("红色", "橙色", "黄色", "粉色", "紫色", "绿色", "薄荷绿", "蓝色", "浅蓝", "花色");
    private static final List<String> CORE_CATEGORIES = Constants.CORE_CATEGORIES;
    private static final List<String> ALL_CATEGORIES = Constants.ALL_CATEGORIES;
    private static final List<String> BOTTOM_CATEGORIES = Constants.BOTTOM_CATEGORIES;
    private static final int SLOT_CAP = 14;

    private final RecommendationMapper recommendationMapper;
    private final FeedbackRuleMapper feedbackRuleMapper;
    private final WeatherMapper weatherMapper;
    private final com.digitalwardrobe.client.UserClient userClient;
    private final ClothingItemMapper clothingItemMapper;
    private final PhotoMapper photoMapper;
    private final TagOptionMapper tagOptionMapper;
    private final CityMapper cityMapper;
    private final QWeatherClient qWeatherClient;
    private final ObjectStorage storage;
    private final AppProperties props;

    public RecommendServiceImpl(RecommendationMapper recommendationMapper, FeedbackRuleMapper feedbackRuleMapper,
                                WeatherMapper weatherMapper, com.digitalwardrobe.client.UserClient userClient,
                                ClothingItemMapper clothingItemMapper, PhotoMapper photoMapper,
                                TagOptionMapper tagOptionMapper, CityMapper cityMapper,
                                QWeatherClient qWeatherClient, ObjectStorage storage, AppProperties props) {
        this.recommendationMapper = recommendationMapper;
        this.feedbackRuleMapper = feedbackRuleMapper;
        this.weatherMapper = weatherMapper;
        this.userClient = userClient;
        this.clothingItemMapper = clothingItemMapper;
        this.photoMapper = photoMapper;
        this.tagOptionMapper = tagOptionMapper;
        this.cityMapper = cityMapper;
        this.qWeatherClient = qWeatherClient;
        this.storage = storage;
        this.props = props;
    }

    private int uid() {
        return UserContextHolder.getUserId();
    }

    // ==================== （11）查询天气 ====================

    @Override
    @Transactional
    public WeatherVO getWeather(String cityId, boolean refresh) {
        String cid = trimToNull(cityId);
        if (cid == null) {
            throw BizException.input("cityId", "请选择城市");
        }
        City city = cityMapper.selectById(cid);
        if (city == null) {
            throw BizException.input("cityId", "所选城市不存在，请重新选择");
        }
        LocalDate today = LocalDate.now(CN);
        Weather snapshot = null;
        if (!refresh) {
            snapshot = weatherMapper.selectReusableService(cid, today);
        }
        if (snapshot == null) {
            QWeatherClient.DailyWeather dw = qWeatherClient.fetchDaily(cid, city.getName());
            if (dw == null || dw.minTempC() == null || dw.phenomenon() == null || dw.phenomenon().isBlank()) {
                throw new BizException(ErrorCode.WEATHER_UNAVAILABLE, ErrorCode.WEATHER_UNAVAILABLE_MSG,
                        Map.of("retryable", true));
            }
            LocalDate date = dw.weatherDate() == null ? today : dw.weatherDate();
            if (!today.equals(date)) {
                log.warn("和风天气返回日期 {} 与当地当天 {} 不一致 cityId={}", date, today, cid);
                throw new BizException(ErrorCode.WEATHER_UNAVAILABLE, ErrorCode.WEATHER_UNAVAILABLE_MSG,
                        Map.of("retryable", true));
            }
            Weather w = new Weather();
            w.setCityId(cid);
            w.setWeatherDate(today);
            w.setMinTempC(dw.minTempC().setScale(4, RoundingMode.HALF_UP));
            String phenomenon = dw.phenomenon().trim();
            w.setPhenomenon(phenomenon.length() > 32 ? phenomenon.substring(0, 32) : phenomenon);
            w.setSource("SERVICE");
            w.setDataAt(dw.dataAt() == null ? LocalDateTime.now().withNano(0) : dw.dataAt().withNano(0));
            List<String> attrs = dw.attributions();
            w.setAttributions(attrs == null || attrs.isEmpty() ? null : JsonUtil.toJson(attrs));
            weatherMapper.insert(w);
            snapshot = w;
            log.info("写入天气快照 snapshotId={} cityId={} date={} temp={} phenomenon={}", w.getSnapshotId(), cid, today,
                    w.getMinTempC(), w.getPhenomenon());
        }
        return toWeatherVO(snapshot);
    }

    // ==================== （1）生成推荐 ====================

    @Override
    @Transactional
    public RecommendationVO generate(GenerateRequest request) {
        if (request == null) {
            throw BizException.input("body", "请求内容不能为空");
        }
        int userId = uid();
        String requestId = requireRequestId(request.requestId());
        Recommendation existing = findByRequestId(userId, requestId);
        if (existing != null) {
            return toRecommendationVO(existing);
        }
        PreferenceVO pref = userClient.getPreference();
        String occasion = trimToNull(request.occasion());
        if (occasion == null) {
            occasion = pref == null ? null : trimToNull(pref.defaultOccasion());
        }
        if (occasion == null) {
            occasion = "日常";
        }
        if (!OCCASIONS.contains(occasion)) {
            throw BizException.input("occasion", "场合取值不合法");
        }
        Weather weather = resolveWeatherForGenerate(userId, request, pref);
        EngineContext ctx = buildContext(userId, weather, occasion);
        Combo best = chooseBest(ctx, Set.of());
        if (best == null) {
            throw wardrobeUnavailable(userId, weather, occasion, ctx);
        }
        LocalDateTime now = LocalDateTime.now().withNano(0);
        Recommendation rec = new Recommendation();
        rec.setOwnerId(userId);
        rec.setRequestId(requestId);
        rec.setSnapshotId(weather.getSnapshotId());
        rec.setOccasion(occasion);
        rec.setReason(buildReason(weather, occasion, best));
        rec.setGeneratedAt(now);
        rec.setDisplayedAt(null);
        rec.setStatus(null);
        rec.setAdoptedAt(null);
        recommendationMapper.insert(rec);
        insertComboItems(rec.getRecommendationId(), ROLE_ORIGINAL, best);
        insertComboItems(rec.getRecommendationId(), ROLE_CURRENT, best);
        log.info("生成推荐 userId={} recId={} requestId={} occasion={} temp={} combo={}", userId,
                rec.getRecommendationId(), requestId, occasion, weather.getMinTempC(), best.key());
        return toRecommendationVO(rec);
    }

    private Weather resolveWeatherForGenerate(int userId, GenerateRequest request, PreferenceVO pref) {
        WeatherInput wi = request.weather();
        if (wi == null) {
            throw BizException.input("weather", "请先获取或设置本次天气");
        }
        String source = wi.source() == null ? "" : wi.source().trim().toUpperCase();
        LocalDate today = LocalDate.now(CN);
        if ("SERVICE".equals(source)) {
            if (wi.snapshotId() == null) {
                throw BizException.input("weather", "缺少天气快照编号，请重新获取天气");
            }
            Weather snap = weatherMapper.selectById(wi.snapshotId());
            if (snap == null || !"SERVICE".equals(snap.getSource())) {
                throw BizException.input("weather", "天气快照不存在，请重新获取天气");
            }
            String reqCity = trimToNull(request.cityId());
            if (reqCity != null && !reqCity.equals(snap.getCityId())) {
                throw BizException.input("cityId", "天气快照与所选城市不一致，请重新获取天气");
            }
            if (cityMapper.selectById(snap.getCityId()) == null) {
                throw BizException.input("cityId", "所选城市不存在，请重新选择");
            }
            if (!today.equals(snap.getWeatherDate())) {
                throw BizException.input("weather", "天气快照已过期，请重新获取天气");
            }
            return snap;
        }
        if ("MANUAL".equals(source)) {
            String cityId = trimToNull(request.cityId());
            if (cityId == null && pref != null) {
                cityId = trimToNull(pref.defaultCityId());
            }
            if (cityId == null) {
                throw BizException.input("cityId", "请先选择城市");
            }
            if (cityMapper.selectById(cityId) == null) {
                throw BizException.input("cityId", "所选城市不存在，请重新选择");
            }
            BigDecimal temp = wi.minTempC();
            if (temp == null) {
                throw BizException.input("weather", "请填写当日最低气温");
            }
            if (temp.doubleValue() < -90 || temp.doubleValue() > 60) {
                throw BizException.input("weather", "气温超出合理范围");
            }
            String phenomenon = trimToNull(wi.phenomenon());
            if (phenomenon == null) {
                throw BizException.input("weather", "请填写天气现象");
            }
            if (phenomenon.length() > 32) {
                throw BizException.input("weather", "天气现象不能超过32个字符");
            }
            if (wi.weatherDate() != null && !today.equals(wi.weatherDate())) {
                throw BizException.input("weather", "手动天气仅可设置为当天");
            }
            Weather w = new Weather();
            w.setCityId(cityId);
            w.setWeatherDate(today);
            w.setMinTempC(temp.setScale(4, RoundingMode.HALF_UP));
            w.setPhenomenon(phenomenon);
            w.setSource("MANUAL");
            w.setDataAt(LocalDateTime.now().withNano(0));
            w.setAttributions(null);
            weatherMapper.insert(w);
            return w;
        }
        throw BizException.input("weather", "天气来源不合法");
    }

    // ==================== （2）当前推荐 ====================

    @Override
    @Transactional
    public Object current(CurrentRequest request) {
        CurrentRequest req = request == null ? new CurrentRequest("READ", null) : request;
        String action = req.action() == null || req.action().isBlank() ? "READ" : req.action().trim().toUpperCase();
        int userId = uid();
        if ("READ".equals(action)) {
            LocalDateTime start = LocalDate.now(CN).atStartOfDay();
            LocalDateTime end = start.plusDays(1);
            Recommendation latest = recommendationMapper.selectOne(Wrappers.<Recommendation>lambdaQuery()
                    .eq(Recommendation::getOwnerId, userId)
                    .isNotNull(Recommendation::getDisplayedAt)
                    .in(Recommendation::getStatus, STATUS_DISPLAYED, STATUS_ADOPTED)
                    .ge(Recommendation::getGeneratedAt, start)
                    .lt(Recommendation::getGeneratedAt, end)
                    .orderByDesc(Recommendation::getDisplayedAt)
                    .orderByDesc(Recommendation::getRecommendationId)
                    .last("LIMIT 1"));
            RecommendationVO currentVO = latest == null ? null : toRecommendationVO(latest);
            List<FeedbackRule> rules = feedbackRuleMapper.selectList(Wrappers.<FeedbackRule>lambdaQuery()
                    .eq(FeedbackRule::getOwnerId, userId).isNull(FeedbackRule::getRevokedAt)
                    .orderByDesc(FeedbackRule::getRuleId));
            List<ActiveRuleVO> activeRules = new ArrayList<>();
            for (FeedbackRule r : rules) {
                activeRules.add(new ActiveRuleVO(r.getRuleId(), r.getType(), r.getItemId(), r.getCombinationKey(),
                        r.getRecommendationId(), r.getCreatedAt()));
            }
            return new CurrentResultVO(currentVO, activeRules);
        }
        if ("CONFIRM_DISPLAY".equals(action)) {
            if (req.recommendationId() == null) {
                throw BizException.input("recommendationId", "推荐编号不能为空");
            }
            Recommendation rec = requireOwnedRecommendation(req.recommendationId());
            if (STATUS_INVALID.equals(rec.getStatus())) {
                throw new BizException(ErrorCode.DATA_ERROR, "当前推荐已失效，请重新生成");
            }
            if (rec.getDisplayedAt() == null) {
                LocalDateTime now = LocalDateTime.now().withNano(0);
                if (now.isBefore(rec.getGeneratedAt())) {
                    now = rec.getGeneratedAt();
                }
                rec.setDisplayedAt(now);
                rec.setStatus(STATUS_DISPLAYED);
                recommendationMapper.updateById(rec);
            }
            return new ConfirmDisplayVO(rec.getRecommendationId(), rec.getStatus(), rec.getDisplayedAt());
        }
        throw BizException.input("action", "操作类型不合法");
    }

    // ==================== （3）换一套推荐 ====================

    @Override
    @Transactional
    public RecommendationVO next(NextRequest request) {
        if (request == null) {
            throw BizException.input("body", "请求内容不能为空");
        }
        int userId = uid();
        String requestId = requireRequestId(request.requestId());
        if (request.recommendationId() == null) {
            throw BizException.input("recommendationId", "推荐编号不能为空");
        }
        Recommendation origin = requireOwnedRecommendation(request.recommendationId());
        if (STATUS_INVALID.equals(origin.getStatus())) {
            throw new BizException(ErrorCode.DATA_ERROR, "当前推荐已失效，请重新生成");
        }
        Recommendation existing = findByRequestId(userId, requestId);
        if (existing != null) {
            return toRecommendationVO(existing);
        }
        List<RecommendationItem> current = currentItems(origin.getRecommendationId());
        List<Integer> currentIds = itemIds(current);
        if (request.expectedItemIds() != null && !sameIds(request.expectedItemIds(), currentIds)) {
            throw conflict(origin);
        }
        Weather weather = weatherMapper.selectById(origin.getSnapshotId());
        if (weather == null) {
            throw new BizException(ErrorCode.DATA_ERROR, "天气数据缺失，请重新获取天气后再试");
        }
        EngineContext ctx = buildContext(userId, weather, origin.getOccasion());
        Set<String> excludeKeys = new HashSet<>();
        excludeKeys.add(keyOf(currentIds));
        Combo best = chooseBest(ctx, excludeKeys);
        if (best == null) {
            throw new BizException(ErrorCode.INPUT_INVALID, "暂无其他可用搭配，请补充衣物或调整条件",
                    ErrorCode.field("wardrobe"));
        }
        LocalDateTime now = LocalDateTime.now().withNano(0);
        Recommendation rec = new Recommendation();
        rec.setOwnerId(userId);
        rec.setRequestId(requestId);
        rec.setSnapshotId(origin.getSnapshotId());
        rec.setOccasion(origin.getOccasion());
        rec.setReason(buildReason(weather, origin.getOccasion(), best));
        rec.setGeneratedAt(now);
        rec.setDisplayedAt(null);
        rec.setStatus(null);
        rec.setAdoptedAt(null);
        recommendationMapper.insert(rec);
        insertComboItems(rec.getRecommendationId(), ROLE_ORIGINAL, best);
        insertComboItems(rec.getRecommendationId(), ROLE_CURRENT, best);
        log.info("换一套推荐 userId={} origin={} newRec={} combo={}", userId, origin.getRecommendationId(),
                rec.getRecommendationId(), best.key());
        return toRecommendationVO(rec);
    }

    // ==================== （4）单件替换 ====================

    @Override
    @Transactional
    public Object replaceItem(ReplaceRequest request) {
        if (request == null) {
            throw BizException.input("body", "请求内容不能为空");
        }
        String action = request.action() == null ? "" : request.action().trim().toUpperCase();
        if (!"LIST".equals(action) && !"APPLY".equals(action)) {
            throw BizException.input("action", "操作类型不合法");
        }
        if (request.recommendationId() == null) {
            throw BizException.input("recommendationId", "推荐编号不能为空");
        }
        if (request.itemId() == null) {
            throw BizException.input("itemId", "请选择要替换的衣物");
        }
        Recommendation rec = requireOwnedRecommendation(request.recommendationId());
        if (STATUS_INVALID.equals(rec.getStatus())) {
            throw new BizException(ErrorCode.DATA_ERROR, "当前推荐已失效，请重新生成");
        }
        List<RecommendationItem> current = currentItems(rec.getRecommendationId());
        List<Integer> currentIds = itemIds(current);
        if (!currentIds.contains(request.itemId())) {
            throw BizException.input("itemId", "该衣物不在当前组合中");
        }
        Weather weather = weatherMapper.selectById(rec.getSnapshotId());
        if (weather == null) {
            throw new BizException(ErrorCode.DATA_ERROR, "天气数据缺失，请重新生成推荐");
        }
        EngineContext ctx = buildContext(uid(), weather, rec.getOccasion());
        ClothingItem target = clothingItemMapper.selectById(request.itemId());
        if (target == null) {
            throw BizException.input("itemId", "该衣物已不存在");
        }
        TagOption targetCat = ctx.tags.get(target.getCategory());
        String targetCategory = targetCat == null ? null : targetCat.getValue();
        if (targetCategory == null || !ctx.byCategory.containsKey(targetCategory)) {
            throw BizException.input("itemId", "该衣物不可替换");
        }

        if ("LIST".equals(action)) {
            List<ItemInfo> candidates = new ArrayList<>();
            for (ItemInfo cand : ctx.byCategory.get(targetCategory)) {
                if (cand.itemId() == request.itemId() || currentIds.contains(cand.itemId())) {
                    continue;
                }
                Combo newCombo = comboWithReplacement(ctx, current, request.itemId(), cand);
                if (newCombo == null || ctx.rejectKeys.contains(newCombo.key())) {
                    continue;
                }
                if (!comboComplete(newCombo)) {
                    continue;
                }
                candidates.add(cand);
            }
            final double temp = ctx.temp;
            final String occasion = ctx.occasion;
            candidates.sort(Comparator.comparingDouble((ItemInfo i) -> -(itemScore(i, temp, occasion)))
                    .thenComparingInt(ItemInfo::itemId));
            List<RecItemVO> vos = new ArrayList<>();
            for (ItemInfo cand : candidates) {
                vos.add(toRecItemVO(cand.itemId(), cand.category(), cand.label(), ctx.tags));
            }
            return new ReplaceListVO(vos);
        }

        // APPLY
        String requestId = requireRequestId(request.requestId());
        if (request.replacementId() == null) {
            throw BizException.input("replacementId", "请选择替代衣物");
        }
        if (request.expectedItemIds() != null && !sameIds(request.expectedItemIds(), currentIds)) {
            throw conflict(rec);
        }
        if (rec.getDisplayedAt() == null || rec.getStatus() == null) {
            throw BizException.input("recommendationId", "请先展示该推荐后再替换衣物");
        }
        int replacementId = request.replacementId();
        if (replacementId == request.itemId() || currentIds.contains(replacementId)) {
            throw BizException.input("replacementId", "替代衣物不能与当前组合中的衣物重复");
        }
        ClothingItem replItem = clothingItemMapper.selectById(replacementId);
        if (replItem == null) {
            throw BizException.input("replacementId", "替代衣物不存在");
        }
        if (!Objects.equals(replItem.getOwnerId(), uid())) {
            throw BizException.forbidden();
        }
        if (replItem.getStatus() == null || replItem.getStatus() != Constants.ITEM_STATUS_NORMAL) {
            throw BizException.input("replacementId", "替代衣物已不可用，请刷新候选列表");
        }
        if (!Objects.equals(replItem.getCategory(), target.getCategory())) {
            throw BizException.input("replacementId", "替代衣物须与当前衣物同品类");
        }
        if (ctx.excluded.contains(replacementId)) {
            throw BizException.input("replacementId", "该衣物已被排除，请先撤销排除或选择其他衣物");
        }
        TagOption replSub = ctx.tags.get(replItem.getSubcategory());
        TagOption replColor = ctx.tags.get(replItem.getPrimaryColor());
        if (replSub == null) {
            throw BizException.input("replacementId", "替代衣物属性不完整");
        }
        String subName = replSub.getValue();
        if ((replItem.getSeasonMask() & seasonMaskForTemp(ctx.temp)) == 0
                || !tempAllowed(subName, ctx.temp) || !occasionOk(targetCategory, subName, rec.getOccasion())) {
            throw BizException.input("replacementId", "替代衣物不符合当前天气或场合，请重新选择");
        }
        ItemInfo replInfo = new ItemInfo(replacementId, replItem.getCategory(), targetCategory, subName,
                replColor == null ? "" : replColor.getValue(), replItem.getSeasonMask(), replItem.getPhotoId());
        Combo newCombo = comboWithReplacement(ctx, current, request.itemId(), replInfo);
        if (newCombo == null || !comboComplete(newCombo)) {
            throw BizException.input("replacementId", "替换后搭配不完整，请重新选择");
        }
        if (ctx.rejectKeys.contains(newCombo.key())) {
            throw BizException.input("replacementId", "替换后的整套搭配已被拒绝，请重新选择");
        }
        // 仅替换 CURRENT 组合中的指定单件，ORIGINAL 与 ADOPTED 保持不变
        List<RecommendationItem> newCurrent = new ArrayList<>();
        int pos = 1;
        for (RecommendationItem ri : current) {
            RecommendationItem copy = new RecommendationItem();
            copy.setRecommendationId(rec.getRecommendationId());
            copy.setSetRole(ROLE_CURRENT);
            copy.setPositionNo(pos++);
            if (ri.getItemId() == request.itemId()) {
                copy.setItemId(replacementId);
                copy.setItemLabel(replInfo.label());
            } else {
                copy.setItemId(ri.getItemId());
                copy.setItemLabel(ri.getItemLabel());
            }
            newCurrent.add(copy);
        }
        recommendationMapper.deleteItems(rec.getRecommendationId(), ROLE_CURRENT);
        for (RecommendationItem ri : newCurrent) {
            recommendationMapper.insertItem(ri);
        }
        String reason = buildReplaceReason(newCombo, replInfo);
        rec.setReason(reason);
        recommendationMapper.updateById(rec);
        List<RecItemVO> items = new ArrayList<>();
        for (RecommendationItem ri : newCurrent) {
            ClothingItem it = clothingItemMapper.selectById(ri.getItemId());
            String cat = it == null ? null : tagValue(ctx.tags, it.getCategory());
            items.add(toRecItemVO(ri.getItemId(), cat, ri.getItemLabel(), ctx.tags));
        }
        log.info("单件替换 userId={} recId={} requestId={} item={} -> {}", uid(), rec.getRecommendationId(), requestId,
                request.itemId(), replacementId);
        return new ReplaceApplyVO(rec.getRecommendationId(), rec.getStatus(), items, reason);
    }

    private Combo comboWithReplacement(EngineContext ctx, List<RecommendationItem> current, int replacedItemId,
                                       ItemInfo replacement) {
        List<ItemInfo> infos = new ArrayList<>();
        for (RecommendationItem ri : current) {
            if (ri.getItemId() == replacedItemId) {
                infos.add(replacement);
            } else {
                ClothingItem ci = clothingItemMapper.selectById(ri.getItemId());
                if (ci == null) {
                    return null;
                }
                ItemInfo info = toItemInfo(ci, ctx.tags);
                if (info == null) {
                    return null;
                }
                infos.add(info);
            }
        }
        return comboFromInfos(infos);
    }

    private static Combo comboFromInfos(List<ItemInfo> infos) {
        ItemInfo coat = null, top = null, bottom = null, dress = null, shoes = null;
        for (ItemInfo i : infos) {
            switch (i.category()) {
                case Constants.CAT_COAT -> coat = i;
                case Constants.CAT_TOP -> top = i;
                case Constants.CAT_PANTS, Constants.CAT_SKIRT -> bottom = i;
                case Constants.CAT_DRESS -> dress = i;
                case Constants.CAT_SHOES -> shoes = i;
                default -> {
                }
            }
        }
        return new Combo(coat, top, bottom, dress, shoes);
    }

    private static boolean comboComplete(Combo c) {
        return c != null && c.basic();
    }

    // ==================== （5）拒绝整套推荐 ====================

    @Override
    @Transactional
    public RuleVO reject(RejectRequest request) {
        if (request == null) {
            throw BizException.input("body", "请求内容不能为空");
        }
        requireRequestId(request.requestId());
        if (request.recommendationId() == null) {
            throw BizException.input("recommendationId", "推荐编号不能为空");
        }
        int userId = uid();
        Recommendation rec = requireOwnedRecommendation(request.recommendationId());
        List<RecommendationItem> current = currentItems(rec.getRecommendationId());
        List<Integer> currentIds = itemIds(current);
        if (request.expectedItemIds() != null && !sameIds(request.expectedItemIds(), currentIds)) {
            throw conflict(rec);
        }
        if (STATUS_INVALID.equals(rec.getStatus())) {
            throw new BizException(ErrorCode.DATA_ERROR, "当前推荐已失效，请重新生成");
        }
        String key = keyOf(currentIds);
        LocalDateTime now = LocalDateTime.now().withNano(0);
        FeedbackRule rule = feedbackRuleMapper.selectOne(Wrappers.<FeedbackRule>lambdaQuery()
                .eq(FeedbackRule::getOwnerId, userId).eq(FeedbackRule::getType, TYPE_REJECT)
                .eq(FeedbackRule::getCombinationKey, key).isNull(FeedbackRule::getRevokedAt)
                .orderByAsc(FeedbackRule::getRuleId).last("LIMIT 1"));
        if (rule == null) {
            rule = new FeedbackRule();
            rule.setOwnerId(userId);
            rule.setRecommendationId(rec.getRecommendationId());
            rule.setType(TYPE_REJECT);
            rule.setItemId(null);
            rule.setCombinationKey(key);
            rule.setCreatedAt(now);
            rule.setRevokedAt(null);
            feedbackRuleMapper.insert(rule);
        }
        invalidateMatching(userId, key, null);
        log.info("整套拒绝 userId={} recId={} ruleId={} key={}", userId, rec.getRecommendationId(), rule.getRuleId(), key);
        return new RuleVO(rule.getRuleId(), TYPE_REJECT, key, null, rec.getRecommendationId(), STATUS_INVALID, "REGENERATE");
    }

    // ==================== （6）撤销拒绝 ====================

    @Override
    @Transactional
    public RevokeVO revokeReject(RevokeRequest request) {
        return revokeRule(request, TYPE_REJECT);
    }

    // ==================== （7）排除单件 ====================

    @Override
    @Transactional
    public RuleVO exclude(ExcludeRequest request) {
        if (request == null) {
            throw BizException.input("body", "请求内容不能为空");
        }
        requireRequestId(request.requestId());
        if (request.recommendationId() == null) {
            throw BizException.input("recommendationId", "推荐编号不能为空");
        }
        if (request.itemId() == null) {
            throw BizException.input("itemId", "请选择要排除的衣物");
        }
        int userId = uid();
        Recommendation rec = requireOwnedRecommendation(request.recommendationId());
        List<RecommendationItem> current = currentItems(rec.getRecommendationId());
        List<Integer> currentIds = itemIds(current);
        if (request.expectedItemIds() != null && !sameIds(request.expectedItemIds(), currentIds)) {
            throw conflict(rec);
        }
        if (!currentIds.contains(request.itemId())) {
            throw BizException.input("itemId", "该衣物不在当前组合中");
        }
        if (STATUS_INVALID.equals(rec.getStatus())) {
            throw new BizException(ErrorCode.DATA_ERROR, "当前推荐已失效，请重新生成");
        }
        int itemId = request.itemId();
        LocalDateTime now = LocalDateTime.now().withNano(0);
        FeedbackRule rule = feedbackRuleMapper.selectOne(Wrappers.<FeedbackRule>lambdaQuery()
                .eq(FeedbackRule::getOwnerId, userId).eq(FeedbackRule::getType, TYPE_EXCLUDE)
                .eq(FeedbackRule::getItemId, itemId).isNull(FeedbackRule::getRevokedAt)
                .orderByAsc(FeedbackRule::getRuleId).last("LIMIT 1"));
        if (rule == null) {
            rule = new FeedbackRule();
            rule.setOwnerId(userId);
            rule.setRecommendationId(rec.getRecommendationId());
            rule.setType(TYPE_EXCLUDE);
            rule.setItemId(itemId);
            rule.setCombinationKey(null);
            rule.setCreatedAt(now);
            rule.setRevokedAt(null);
            feedbackRuleMapper.insert(rule);
        }
        invalidateMatching(userId, null, itemId);
        log.info("单件排除 userId={} recId={} ruleId={} itemId={}", userId, rec.getRecommendationId(), rule.getRuleId(), itemId);
        return new RuleVO(rule.getRuleId(), TYPE_EXCLUDE, null, itemId, rec.getRecommendationId(), STATUS_INVALID, "REGENERATE");
    }

    // ==================== （8）撤销排除 ====================

    @Override
    @Transactional
    public RevokeVO revokeExclude(RevokeRequest request) {
        return revokeRule(request, TYPE_EXCLUDE);
    }

    private RevokeVO revokeRule(RevokeRequest request, String expectedType) {
        if (request == null || request.ruleId() == null) {
            throw BizException.input("ruleId", "反馈规则编号不能为空");
        }
        FeedbackRule rule = feedbackRuleMapper.selectById(request.ruleId());
        if (rule == null) {
            throw BizException.notFound("反馈规则不存在");
        }
        if (!Objects.equals(rule.getOwnerId(), uid())) {
            throw BizException.forbidden();
        }
        if (!expectedType.equals(rule.getType())) {
            throw BizException.input("ruleId", "反馈规则类型不匹配");
        }
        if (rule.getRevokedAt() == null) {
            LocalDateTime now = LocalDateTime.now().withNano(0);
            if (rule.getCreatedAt() != null && now.isBefore(rule.getCreatedAt())) {
                now = rule.getCreatedAt();
            }
            rule.setRevokedAt(now);
            feedbackRuleMapper.updateById(rule);
        }
        return new RevokeVO(rule.getRuleId(), false, rule.getRevokedAt());
    }

    /**
     * 将命中生效规则的本人推荐标为已失效：combinationKey 非空时按整套组合匹配，itemId 非空时按包含该件匹配。
     */
    private void invalidateMatching(int userId, String combinationKey, Integer itemId) {
        List<Recommendation> candidates = recommendationMapper.selectList(Wrappers.<Recommendation>lambdaQuery()
                .eq(Recommendation::getOwnerId, userId)
                .and(w -> w.isNull(Recommendation::getStatus).or().ne(Recommendation::getStatus, STATUS_INVALID)));
        for (Recommendation r : candidates) {
            List<RecommendationItem> items = currentItems(r.getRecommendationId());
            List<Integer> ids = itemIds(items);
            boolean hit = (combinationKey != null && combinationKey.equals(keyOf(ids)))
                    || (itemId != null && ids.contains(itemId));
            if (hit) {
                r.setStatus(STATUS_INVALID);
                recommendationMapper.updateById(r);
            }
        }
    }

    // ==================== （9）采用搭配 ====================

    @Override
    @Transactional
    public AdoptVO adopt(AdoptRequest request) {
        if (request == null) {
            throw BizException.input("body", "请求内容不能为空");
        }
        requireRequestId(request.requestId());
        if (request.recommendationId() == null) {
            throw BizException.input("recommendationId", "推荐编号不能为空");
        }
        int userId = uid();
        Recommendation rec = requireOwnedRecommendation(request.recommendationId());
        if (STATUS_INVALID.equals(rec.getStatus())) {
            throw new BizException(ErrorCode.DATA_ERROR, "当前推荐已失效，请重新生成");
        }
        List<RecommendationItem> current = currentItems(rec.getRecommendationId());
        List<Integer> currentIds = itemIds(current);
        if (request.expectedItemIds() != null && !sameIds(request.expectedItemIds(), currentIds)) {
            throw conflict(rec);
        }
        if (rec.getDisplayedAt() == null || rec.getStatus() == null) {
            throw BizException.input("recommendationId", "请先展示该推荐后再采用");
        }
        for (Integer id : currentIds) {
            ClothingItem item = clothingItemMapper.selectById(id);
            if (item == null || !Objects.equals(item.getOwnerId(), userId)
                    || item.getStatus() == null || item.getStatus() != Constants.ITEM_STATUS_NORMAL) {
                throw new BizException(ErrorCode.DATA_ERROR, "当前搭配中有衣物已不可用，请重新生成推荐");
            }
        }
        LocalDateTime now = LocalDateTime.now().withNano(0);
        if (rec.getAdoptedAt() == null) {
            LocalDateTime adoptedAt = now.isBefore(rec.getDisplayedAt()) ? rec.getDisplayedAt() : now;
            rec.setAdoptedAt(adoptedAt);
        }
        rec.setStatus(STATUS_ADOPTED);
        recommendationMapper.updateById(rec);
        // 保存已采用明细（按当前组合）
        recommendationMapper.deleteItems(rec.getRecommendationId(), ROLE_ADOPTED);
        int pos = 1;
        for (RecommendationItem ri : current) {
            RecommendationItem copy = new RecommendationItem();
            copy.setRecommendationId(rec.getRecommendationId());
            copy.setSetRole(ROLE_ADOPTED);
            copy.setItemId(ri.getItemId());
            copy.setPositionNo(pos++);
            copy.setItemLabel(ri.getItemLabel());
            recommendationMapper.insertItem(copy);
        }
        log.info("采用搭配 userId={} recId={} adoptedAt={}", userId, rec.getRecommendationId(), rec.getAdoptedAt());
        return new AdoptVO(rec.getRecommendationId(), STATUS_ADOPTED, rec.getAdoptedAt(), currentIds);
    }

    // ==================== （10）推荐统计 ====================

    @Override
    public Object getStats(StatsQuery query) {
        StatsQuery q = query == null ? new StatsQuery() : query;
        int userId = uid();
        String view = trimToNull(q.getView());
        view = view == null ? "SUMMARY" : view.toUpperCase();
        if (!"SUMMARY".equals(view) && !"DETAIL".equals(view)) {
            throw BizException.input("view", "统计视图取值不合法");
        }
        ZoneId zone;
        String tzText = trimToNull(q.getTimeZone());
        if (tzText == null) {
            tzText = "Asia/Shanghai";
            zone = CN;
        } else {
            try {
                zone = ZoneId.of(tzText);
            } catch (Exception e) {
                throw BizException.input("timeZone", "时区不合法");
            }
        }
        LocalDate today = LocalDate.now(zone);
        String rangeText = trimToNull(q.getRange());
        String rangeNorm = rangeText == null ? "7D" : rangeText.toUpperCase();
        LocalDate start;
        LocalDate end;
        if ("7D".equals(rangeNorm) || "7".equals(rangeNorm) || "DEFAULT".equals(rangeNorm) || "LAST_7_DAYS".equals(rangeNorm)) {
            start = today.minusDays(6);
            end = today;
        } else if ("30D".equals(rangeNorm) || "30".equals(rangeNorm) || "LAST_30_DAYS".equals(rangeNorm)) {
            start = today.minusDays(29);
            end = today;
        } else if ("CUSTOM".equals(rangeNorm)) {
            if (trimToNull(q.getStartDate()) == null || trimToNull(q.getEndDate()) == null) {
                throw BizException.input("startDate", "自定义范围须填写开始日期和结束日期");
            }
            start = parseDate(q.getStartDate(), "startDate");
            end = parseDate(q.getEndDate(), "endDate");
            if (start.isAfter(end)) {
                throw BizException.input("startDate", "开始日期不能晚于结束日期");
            }
            if (ChronoUnit.DAYS.between(start, end) > 366) {
                throw BizException.input("range", "统计时间范围不能超过366天");
            }
        } else {
            throw BizException.input("range", "统计范围取值不合法");
        }
        String occasion = trimToNull(q.getOccasion());
        if (occasion == null || "全部".equals(occasion) || "ALL".equalsIgnoreCase(occasion)) {
            occasion = null;
        } else if (!OCCASIONS.contains(occasion)) {
            throw BizException.input("occasion", "场合取值不合法");
        }
        String phenomenon = trimToNull(q.getPhenomenon());
        if (phenomenon == null || "全部".equals(phenomenon) || "ALL".equalsIgnoreCase(phenomenon)) {
            phenomenon = null;
        } else if (phenomenon.length() > 32) {
            throw BizException.input("phenomenon", "天气现象取值不合法");
        }
        String asOf = OffsetDateTime.now(zone).truncatedTo(ChronoUnit.SECONDS)
                .format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);

        // 读取本人已成功展示（displayedAt 非空）的推荐，按生成日期、场合与天气现象筛选
        List<Recommendation> all = recommendationMapper.selectList(Wrappers.<Recommendation>lambdaQuery()
                .eq(Recommendation::getOwnerId, userId)
                .isNotNull(Recommendation::getDisplayedAt)
                .orderByDesc(Recommendation::getGeneratedAt)
                .orderByDesc(Recommendation::getRecommendationId));
        Map<Long, Weather> weatherCache = new HashMap<>();
        Map<Integer, Boolean> everRejectedCache = new HashMap<>();
        Set<Integer> rejectedRecIds = new HashSet<>();
        for (FeedbackRule r : feedbackRuleMapper.selectList(Wrappers.<FeedbackRule>lambdaQuery()
                .eq(FeedbackRule::getOwnerId, userId).eq(FeedbackRule::getType, TYPE_REJECT))) {
            if (r.getRecommendationId() != null) {
                rejectedRecIds.add(r.getRecommendationId());
            }
        }
        List<StatRec> matched = new ArrayList<>();
        for (Recommendation rec : all) {
            LocalDate localDate = localDateOf(rec.getGeneratedAt(), zone);
            if (localDate.isBefore(start) || localDate.isAfter(end)) {
                continue;
            }
            if (occasion != null && !occasion.equals(rec.getOccasion())) {
                continue;
            }
            Weather w = weatherCache.computeIfAbsent(rec.getSnapshotId(), weatherMapper::selectById);
            String ph = w == null ? null : w.getPhenomenon();
            if (phenomenon != null && !phenomenon.equals(ph)) {
                continue;
            }
            boolean adopted = rec.getAdoptedAt() != null;
            boolean rejected = rejectedRecIds.contains(rec.getRecommendationId());
            matched.add(new StatRec(rec, localDate, ph, adopted, rejected));
        }

        if ("DETAIL".equals(view)) {
            String metric = trimToNull(q.getMetric());
            metric = metric == null ? "TOTAL" : metric.toUpperCase();
            LocalDate day = trimToNull(q.getDay()) == null ? null : parseDate(q.getDay(), "day");
            List<StatRowVO> rows = new ArrayList<>();
            for (StatRec sr : matched) {
                if (day != null && !day.equals(sr.localDate)) {
                    continue;
                }
                switch (metric) {
                    case "TOTAL", "SUCCESS" -> {
                    }
                    case "ADOPTED", "RATE" -> {
                        if (!sr.adopted) {
                            continue;
                        }
                    }
                    case "REJECTED" -> {
                        if (!sr.rejected) {
                            continue;
                        }
                    }
                    default -> throw BizException.input("metric", "统计指标取值不合法");
                }
                List<StatRowItemVO> originalItems = new ArrayList<>();
                for (RecommendationItem ri : recommendationMapper.selectItems(sr.rec.getRecommendationId(), ROLE_ORIGINAL)) {
                    originalItems.add(new StatRowItemVO(ri.getItemId(), ri.getItemLabel(), thumbnailUrl(ri.getItemId())));
                }
                rows.add(new StatRowVO(sr.rec.getRecommendationId(), sr.rec.getGeneratedAt(), sr.rec.getOccasion(),
                        sr.phenomenon, sr.adopted, sr.rejected, originalItems));
            }
            return new StatsDetailVO(asOf, rows);
        }

        int successCount = matched.size();
        int adoptedCount = 0;
        int rejectedCount = 0;
        Map<LocalDate, int[]> dailyMap = new LinkedHashMap<>();
        for (LocalDate d = start; !d.isAfter(end); d = d.plusDays(1)) {
            dailyMap.put(d, new int[3]);
        }
        Map<String, Integer> occasionMap = new LinkedHashMap<>();
        for (String o : OCCASION_ORDER) {
            occasionMap.put(o, 0);
        }
        for (StatRec sr : matched) {
            if (sr.adopted) {
                adoptedCount++;
            }
            if (sr.rejected) {
                rejectedCount++;
            }
            int[] arr = dailyMap.get(sr.localDate);
            if (arr != null) {
                arr[0]++;
                if (sr.adopted) {
                    arr[1]++;
                }
                if (sr.rejected) {
                    arr[2]++;
                }
            }
            occasionMap.merge(sr.rec.getOccasion(), 1, Integer::sum);
        }
        List<DailyStatVO> daily = new ArrayList<>();
        for (Map.Entry<LocalDate, int[]> e : dailyMap.entrySet()) {
            int[] arr = e.getValue();
            daily.add(new DailyStatVO(e.getKey().toString(), arr[0], arr[1], arr[2], rate(arr[1], arr[0])));
        }
        List<OccasionStatVO> byOccasion = new ArrayList<>();
        for (Map.Entry<String, Integer> e : occasionMap.entrySet()) {
            if (e.getValue() > 0) {
                byOccasion.add(new OccasionStatVO(e.getKey(), e.getValue()));
            }
        }
        StatsFiltersVO filters = new StatsFiltersVO(start.toString(), end.toString(), tzText, occasion, phenomenon);
        return new StatsSummaryVO(filters, asOf, successCount, adoptedCount, rejectedCount,
                rate(adoptedCount, successCount), daily, byOccasion);
    }

    private record StatRec(Recommendation rec, LocalDate localDate, String phenomenon, boolean adopted, boolean rejected) {
    }

    private static LocalDate localDateOf(LocalDateTime localDateTime, ZoneId zone) {
        if (localDateTime == null) {
            return LocalDate.MIN;
        }
        return localDateTime.atZone(CN).withZoneSameInstant(zone).toLocalDate();
    }

    private static Double rate(int numerator, int denominator) {
        if (denominator <= 0) {
            return null;
        }
        return Math.round(numerator * 1000.0 / denominator) / 10.0;
    }

    private static LocalDate parseDate(String text, String field) {
        try {
            return LocalDate.parse(text.trim());
        } catch (DateTimeParseException e) {
            throw BizException.input(field, "日期格式不正确，应为 yyyy-MM-dd");
        }
    }

    // ==================== （12）衣物引用检查 ====================

    @Override
    public ItemReferenceVO itemReference(int itemId) {
        int userId = uid();
        Recommendation latest = recommendationMapper.selectOne(Wrappers.<Recommendation>lambdaQuery()
                .eq(Recommendation::getOwnerId, userId)
                .isNotNull(Recommendation::getDisplayedAt)
                .in(Recommendation::getStatus, STATUS_DISPLAYED, STATUS_ADOPTED)
                .orderByDesc(Recommendation::getDisplayedAt)
                .orderByDesc(Recommendation::getRecommendationId)
                .last("LIMIT 1"));
        if (latest == null) {
            return new ItemReferenceVO(itemId, false, null);
        }
        boolean referenced = itemIds(currentItems(latest.getRecommendationId())).contains(itemId);
        return new ItemReferenceVO(itemId, referenced, referenced ? latest.getRecommendationId() : null);
    }

    // ==================== （13）读取推荐当前单品 ====================

    @Override
    public RecommendItemsVO getItems(int recommendationId) {
        Recommendation rec = requireOwnedRecommendation(recommendationId);
        if (STATUS_INVALID.equals(rec.getStatus())) {
            throw new BizException(ErrorCode.DATA_ERROR, "推荐已失效，请重新生成");
        }
        if (rec.getDisplayedAt() == null) {
            throw BizException.input("recommendationId", "推荐尚未展示，无法用于试穿或保存搭配");
        }
        return new RecommendItemsVO(recommendationId, itemIds(currentItems(recommendationId)));
    }

    // ==================== 规则推荐引擎 ====================

    private record ItemInfo(int itemId, int categoryId, String category, String sub, String color, int seasonMask,
                            Integer photoId) {
        String label() {
            return (color == null ? "" : color) + (sub == null ? "" : sub);
        }
    }

    private record Combo(ItemInfo coat, ItemInfo top, ItemInfo bottom, ItemInfo dress, ItemInfo shoes) {
        List<ItemInfo> items() {
            List<ItemInfo> list = new ArrayList<>(5);
            if (coat != null) {
                list.add(coat);
            }
            if (dress != null) {
                list.add(dress);
            }
            if (top != null) {
                list.add(top);
            }
            if (bottom != null) {
                list.add(bottom);
            }
            if (shoes != null) {
                list.add(shoes);
            }
            return list;
        }

        /** 基本搭配结构：上装 + 裤装/裙装 + 鞋履，或连体装 + 鞋履；外套为可选叠加。 */
        boolean basic() {
            boolean separates = top != null && bottom != null && dress == null;
            boolean onePiece = dress != null && top == null && bottom == null;
            return (separates || onePiece) && shoes != null;
        }

        String key() {
            return items().stream().map(i -> String.valueOf(i.itemId())).sorted(Comparator.comparingInt(Integer::parseInt))
                    .collect(Collectors.joining(","));
        }
    }

    private static final class EngineContext {
        final Map<Integer, TagOption> tags;
        final Map<String, List<ItemInfo>> byCategory;
        final Set<Integer> excluded;
        final Set<String> rejectKeys;
        final double temp;
        final String occasion;

        EngineContext(Map<Integer, TagOption> tags, Map<String, List<ItemInfo>> byCategory, Set<Integer> excluded,
                      Set<String> rejectKeys, double temp, String occasion) {
            this.tags = tags;
            this.byCategory = byCategory;
            this.excluded = excluded;
            this.rejectKeys = rejectKeys;
            this.temp = temp;
            this.occasion = occasion;
        }
    }

    private EngineContext buildContext(int ownerId, Weather weather, String occasion) {
        Map<Integer, TagOption> tags = tagMap();
        List<ClothingItem> items = clothingItemMapper.selectList(Wrappers.<ClothingItem>lambdaQuery()
                .eq(ClothingItem::getOwnerId, ownerId).eq(ClothingItem::getStatus, Constants.ITEM_STATUS_NORMAL));
        Set<Integer> excluded = new HashSet<>();
        Set<String> rejectKeys = new HashSet<>();
        for (FeedbackRule r : feedbackRuleMapper.selectList(Wrappers.<FeedbackRule>lambdaQuery()
                .eq(FeedbackRule::getOwnerId, ownerId).isNull(FeedbackRule::getRevokedAt))) {
            if (TYPE_EXCLUDE.equals(r.getType()) && r.getItemId() != null) {
                excluded.add(r.getItemId());
            } else if (TYPE_REJECT.equals(r.getType()) && r.getCombinationKey() != null) {
                rejectKeys.add(r.getCombinationKey());
            }
        }
        double temp = weather.getMinTempC() == null ? 20.0 : weather.getMinTempC().doubleValue();
        int seasonMask = seasonMaskForTemp(temp);
        Map<String, List<ItemInfo>> byCategory = new HashMap<>();
        for (String c : CORE_CATEGORIES) {
            byCategory.put(c, new ArrayList<>());
        }
        for (ClothingItem ci : items) {
            if (excluded.contains(ci.getItemId())) {
                continue;
            }
            ItemInfo info = toItemInfo(ci, tags);
            if (info == null || !byCategory.containsKey(info.category())) {
                continue;
            }
            if ((info.seasonMask() & seasonMask) == 0) {
                continue;
            }
            if (!tempAllowed(info.sub(), temp)) {
                continue;
            }
            if (!occasionOk(info.category(), info.sub(), occasion)) {
                continue;
            }
            byCategory.get(info.category()).add(info);
        }
        for (List<ItemInfo> list : byCategory.values()) {
            list.sort(Comparator.comparingDouble((ItemInfo i) -> -itemScore(i, temp, occasion))
                    .thenComparingInt(ItemInfo::itemId));
            if (list.size() > SLOT_CAP) {
                list.subList(SLOT_CAP, list.size()).clear();
            }
        }
        return new EngineContext(tags, byCategory, excluded, rejectKeys, temp, occasion);
    }

    private ItemInfo toItemInfo(ClothingItem ci, Map<Integer, TagOption> tags) {
        TagOption cat = tags.get(ci.getCategory());
        TagOption sub = tags.get(ci.getSubcategory());
        if (cat == null || sub == null) {
            return null;
        }
        TagOption color = tags.get(ci.getPrimaryColor());
        return new ItemInfo(ci.getItemId(), ci.getCategory(), cat.getValue(), sub.getValue(),
                color == null ? "" : color.getValue(), ci.getSeasonMask() == null ? 0 : ci.getSeasonMask(),
                ci.getPhotoId());
    }

    /**
     * 按气温给出可接受的适用季节位掩码：≥26 夏；18–26 春/夏/秋；10–18 春/秋/冬；<10 冬。
     */
    private static int seasonMaskForTemp(double temp) {
        if (temp >= 26) {
            return 2;
        }
        if (temp >= 18) {
            return 1 | 2 | 4;
        }
        if (temp >= 10) {
            return 1 | 4 | 8;
        }
        return 8;
    }

    private static double[] tempRange(String sub) {
        return switch (sub) {
            case "羽绒服", "羽绒马甲" -> new double[]{-100, 12};
            case "棉服", "保暖外套" -> new double[]{-100, 14};
            case "雪地靴" -> new double[]{-100, 15};
            case "呢大衣" -> new double[]{-100, 16};
            case "毛衣", "抓绒外套" -> new double[]{-100, 18};
            case "短靴", "长靴" -> new double[]{-100, 22};
            case "卫衣", "连帽卫衣", "针织开衫" -> new double[]{-100, 24};
            case "风衣" -> new double[]{-100, 25};
            case "夹克", "牛仔外套", "皮衣", "棒球服", "飞行夹克", "冲锋衣", "运动外套", "雨衣", "马甲" ->
                    new double[]{-100, 26};
            case "衬衣", "针织连衣裙", "衬衣裙", "背带裙", "连体裤" -> new double[]{10, 100};
            case "T恤", "雪纺衫", "连衣裙" -> new double[]{20, 100};
            case "背心", "吊带衫", "吊带连衣裙" -> new double[]{24, 100};
            case "短裤", "牛仔短裤", "运动短裤", "西装短裤", "短裙", "连体短裤", "凉鞋", "拖鞋" ->
                    new double[]{22, 100};
            case "半身裙", "百褶裙", "牛仔裙", "A字裙", "长裙" -> new double[]{18, 100};
            default -> new double[]{-100, 100};
        };
    }

    private static boolean tempAllowed(String sub, double temp) {
        double[] r = tempRange(sub);
        return temp >= r[0] && temp <= r[1];
    }

    private static boolean occasionOk(String category, String sub, String occasion) {
        if (occasion == null) {
            return true;
        }
        return switch (occasion) {
            case "运动" -> switch (category) {
                case "上装" -> Set.of("T恤", "Polo衫", "卫衣", "连帽卫衣", "背心", "打底衫").contains(sub);
                case "裤装" -> Set.of("运动裤", "卫裤", "束脚裤", "短裤", "运动短裤", "休闲裤", "工装裤",
                        "牛仔裤", "骑行裤", "瑜伽裤", "打底裤").contains(sub);
                case "裙装" -> Set.of("短裙", "半身裙").contains(sub);
                case "连体装" -> Set.of("连体裤", "连体短裤").contains(sub);
                case "鞋履" -> Set.of("运动鞋", "跑鞋", "板鞋", "帆布鞋").contains(sub);
                case "外套" -> Set.of("夹克", "羽绒服", "棒球服", "飞行夹克", "运动外套", "冲锋衣", "抓绒外套",
                        "羽绒马甲").contains(sub);
                default -> true;
            };
            case "正式" -> switch (category) {
                case "上装" -> Set.of("衬衣", "毛衣", "针织衫", "针织开衫", "Polo衫", "打底衫").contains(sub);
                case "裤装" -> Set.of("西裤", "西装短裤", "休闲裤").contains(sub);
                case "裙装" -> Set.of("半身裙", "百褶裙", "A字裙", "长裙", "牛仔裙").contains(sub);
                case "连体装" -> Set.of("连衣裙", "针织连衣裙", "衬衣裙").contains(sub);
                case "鞋履" -> Set.of("皮鞋", "乐福鞋", "高跟鞋", "短靴", "长靴").contains(sub);
                case "外套" -> Set.of("西装外套", "呢大衣", "风衣").contains(sub);
                default -> true;
            };
            case "通勤" -> switch (category) {
                case "上装" -> !Set.of("背心", "吊带衫").contains(sub);
                case "裤装" -> !Set.of("短裤", "牛仔短裤", "运动短裤", "西装短裤", "骑行裤", "瑜伽裤",
                        "打底裤").contains(sub);
                case "裙装" -> !"短裙".equals(sub);
                case "连体装" -> !Set.of("连体短裤", "吊带连衣裙").contains(sub);
                case "鞋履" -> !Set.of("凉鞋", "拖鞋").contains(sub);
                default -> true;
            };
            default -> true;
        };
    }

    private static double itemScore(ItemInfo it, double temp, String occasion) {
        double s = 0;
        String sub = it.sub();
        if (Set.of("短裤", "牛仔短裤", "运动短裤", "西装短裤", "T恤", "背心", "吊带衫", "雪纺衫", "凉鞋", "拖鞋",
                "半身裙", "短裙", "连衣裙", "吊带连衣裙", "连体短裤").contains(sub)) {
            if (temp >= 26) {
                s += 2;
            } else if (temp >= 22) {
                s += 1;
            }
        } else if ("羽绒服".equals(sub)) {
            s += temp < 5 ? 3 : (temp < 10 ? 2 : 1);
        } else if (Set.of("棉服", "羽绒马甲").contains(sub)) {
            if (temp < 5) {
                s += 2;
            } else if (temp < 10) {
                s += 1;
            }
        } else if ("呢大衣".equals(sub)) {
            if (temp < 10) {
                s += 2;
            } else if (temp < 14) {
                s += 1;
            }
        } else if ("毛衣".equals(sub)) {
            if (temp < 12) {
                s += 2;
            } else if (temp < 16) {
                s += 1;
            }
        } else if (Set.of("卫衣", "连帽卫衣").contains(sub)) {
            if (temp < 18) {
                s += 2;
            } else if (temp < 22) {
                s += 1;
            }
        } else if ("风衣".equals(sub)) {
            if (temp >= 10 && temp <= 20) {
                s += 2;
            }
        } else if (Set.of("夹克", "牛仔外套").contains(sub)) {
            if (temp >= 8 && temp <= 20) {
                s += 1;
            }
        } else if (Set.of("短靴", "长靴", "雪地靴").contains(sub)) {
            if (temp < 12) {
                s += 1;
            }
        } else if (Set.of("衬衣", "针织衫", "针织开衫").contains(sub)) {
            if (temp >= 14 && temp <= 26) {
                s += 1;
            }
        }
        if (occasion != null) {
            switch (occasion) {
                case "运动" -> {
                    if ("运动鞋".equals(sub)) {
                        s += 3;
                    } else if (Set.of("跑鞋", "板鞋", "帆布鞋").contains(sub)) {
                        s += 2;
                    }
                    if (Set.of("卫衣", "连帽卫衣", "T恤", "运动裤", "卫裤", "运动短裤", "运动套装", "运动外套",
                            "棒球服", "冲锋衣", "瑜伽裤").contains(sub)) {
                        s += 1;
                    }
                }
                case "正式" -> {
                    if ("皮鞋".equals(sub)) {
                        s += 2;
                    } else if ("西装外套".equals(sub)) {
                        s += 3;
                    } else if (Set.of("衬衣", "西裤").contains(sub)) {
                        s += 2;
                    } else if (Set.of("半身裙", "百褶裙", "A字裙", "长裙", "连衣裙", "毛衣", "针织衫", "呢大衣",
                            "西装套装", "高跟鞋", "乐福鞋", "西装短裤").contains(sub)) {
                        s += 1;
                    }
                }
                case "通勤" -> {
                    if (Set.of("衬衣", "针织衫", "针织开衫", "西裤", "皮鞋", "乐福鞋", "西装外套", "风衣", "呢大衣",
                            "半身裙", "阔腿裤").contains(sub)) {
                        s += 1;
                    }
                }
                default -> {
                }
            }
        }
        if (NEUTRAL_COLORS.contains(it.color())) {
            s += 1;
        }
        return s;
    }

    private double comboScore(Combo combo, EngineContext ctx) {
        double s = 0;
        int saturated = 0;
        for (ItemInfo i : combo.items()) {
            s += itemScore(i, ctx.temp, ctx.occasion);
            if (SATURATED_COLORS.contains(i.color())) {
                saturated++;
            }
        }
        if (combo.coat() != null) {
            s += ctx.temp < 10 ? 3.0 : 1.5;
        }
        if (saturated == 0) {
            s += 1.0;
        } else if (saturated >= 3) {
            s -= 3.0;
        } else if (saturated == 2) {
            s -= 0.5;
        }
        return s;
    }

    private Combo chooseBest(EngineContext ctx, Set<String> excludeKeys) {
        List<ItemInfo> tops = ctx.byCategory.getOrDefault("上装", List.of());
        List<ItemInfo> shoes = ctx.byCategory.getOrDefault("鞋履", List.of());
        List<ItemInfo> coats = ctx.byCategory.getOrDefault("外套", List.of());
        List<ItemInfo> bottoms = new ArrayList<>();
        for (String c : BOTTOM_CATEGORIES) {
            bottoms.addAll(ctx.byCategory.getOrDefault(c, List.of()));
        }
        List<ItemInfo> dresses = ctx.byCategory.getOrDefault("连体装", List.of());
        if (shoes.isEmpty()) {
            return null;
        }
        boolean hasSeparates = !tops.isEmpty() && !bottoms.isEmpty();
        boolean hasOnePiece = !dresses.isEmpty();
        if (!hasSeparates && !hasOnePiece) {
            return null;
        }
        boolean coatAllowed = ctx.temp < 18 && !coats.isEmpty();
        boolean coatRequired = ctx.temp < 10 && !coats.isEmpty();
        List<ItemInfo> coatOptions = new ArrayList<>();
        if (!coatAllowed || !coatRequired) {
            coatOptions.add(null);
        }
        if (coatAllowed) {
            coatOptions.addAll(coats);
        }
        Combo best = null;
        double bestScore = Double.NEGATIVE_INFINITY;
        String bestKey = null;
        if (hasSeparates) {
            for (ItemInfo top : tops) {
                for (ItemInfo bottom : bottoms) {
                    for (ItemInfo shoe : shoes) {
                        for (ItemInfo coat : coatOptions) {
                            Combo c = new Combo(coat, top, bottom, null, shoe);
                            if (!acceptCombo(c, ctx, excludeKeys)) {
                                continue;
                            }
                            double sc = comboScore(c, ctx);
                            String key = c.key();
                            if (best == null || sc > bestScore || (sc == bestScore && key.compareTo(bestKey) < 0)) {
                                best = c;
                                bestScore = sc;
                                bestKey = key;
                            }
                        }
                    }
                }
            }
        }
        if (hasOnePiece) {
            for (ItemInfo dress : dresses) {
                for (ItemInfo shoe : shoes) {
                    for (ItemInfo coat : coatOptions) {
                        Combo c = new Combo(coat, null, null, dress, shoe);
                        if (!acceptCombo(c, ctx, excludeKeys)) {
                            continue;
                        }
                        double sc = comboScore(c, ctx);
                        String key = c.key();
                        if (best == null || sc > bestScore || (sc == bestScore && key.compareTo(bestKey) < 0)) {
                            best = c;
                            bestScore = sc;
                            bestKey = key;
                        }
                    }
                }
            }
        }
        return best;
    }

    private boolean acceptCombo(Combo c, EngineContext ctx, Set<String> excludeKeys) {
        String key = c.key();
        if (ctx.rejectKeys.contains(key) || excludeKeys.contains(key)) {
            return false;
        }
        for (ItemInfo i : c.items()) {
            if (ctx.excluded.contains(i.itemId())) {
                return false;
            }
        }
        return true;
    }

    private void insertComboItems(int recommendationId, String role, Combo combo) {
        int pos = 1;
        for (ItemInfo info : combo.items()) {
            RecommendationItem ri = new RecommendationItem();
            ri.setRecommendationId(recommendationId);
            ri.setSetRole(role);
            ri.setItemId(info.itemId());
            ri.setPositionNo(pos++);
            ri.setItemLabel(info.label());
            recommendationMapper.insertItem(ri);
        }
    }

    private String buildReason(Weather weather, String occasion, Combo c) {
        String temp = plain(weather.getMinTempC());
        StringBuilder sb = new StringBuilder("最低气温 ").append(temp).append(" ℃，");
        if (c.coat() != null) {
            sb.append(c.coat().label()).append("叠穿");
        }
        if (c.dress() != null) {
            sb.append(c.dress().label()).append("配").append(c.shoes().label());
        } else {
            sb.append(c.top().label()).append("配").append(c.bottom().label()).append("和").append(c.shoes().label());
        }
        sb.append("，适合").append(occasion).append("出行。");
        return sb.toString();
    }

    private String buildReplaceReason(Combo combo, ItemInfo replaced) {
        ItemInfo other = null;
        if (combo.dress() != null && combo.dress() != replaced) {
            other = combo.dress();
        } else if (combo.shoes() != null && combo.shoes() != replaced) {
            other = combo.shoes();
        } else if (combo.top() != null && combo.top() != replaced) {
            other = combo.top();
        } else if (combo.bottom() != null && combo.bottom() != replaced) {
            other = combo.bottom();
        }
        String newLabel = replaced.label();
        if (other == null || other.label().isEmpty() || other.label().equals(newLabel)) {
            return newLabel + "适合当天气温，其余衣物保持不变。";
        }
        return newLabel + "与" + other.label() + "适合当天气温，其余衣物保持不变。";
    }

    /**
     * 无法生成推荐时区分三类原因：
     * 1. 衣橱结构上无法组成基本搭配（缺少 上装+裤装/裙装 或 连体装、或缺少鞋履）—— WARDROBE_INCOMPLETE；
     * 2. 结构完整但当前天气/场合下组成基本搭配所需的品类没有合适单品—— NO_MATCHING_ITEMS；
     * 3. 结构完整且有可选单品，但所有候选组合都已被整套拒绝—— ALL_COMBINATIONS_REJECTED。
     */
    private BizException wardrobeUnavailable(int userId, Weather weather, String occasion, EngineContext ctx) {
        Map<Integer, TagOption> tags = ctx.tags;
        List<ClothingItem> ownedItems = clothingItemMapper.selectList(Wrappers.<ClothingItem>lambdaQuery()
                .eq(ClothingItem::getOwnerId, userId).eq(ClothingItem::getStatus, Constants.ITEM_STATUS_NORMAL));
        Map<String, Integer> ownedCounts = new LinkedHashMap<>();
        for (String c : CORE_CATEGORIES) {
            ownedCounts.put(c, 0);
        }
        for (ClothingItem ci : ownedItems) {
            TagOption cat = tags.get(ci.getCategory());
            if (cat != null && ownedCounts.containsKey(cat.getValue())) {
                ownedCounts.merge(cat.getValue(), 1, Integer::sum);
            }
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("field", "wardrobe");
        data.put("ownedCounts", ownedCounts);

        int ownedTop = ownedCounts.getOrDefault("上装", 0);
        int ownedPants = ownedCounts.getOrDefault("裤装", 0);
        int ownedSkirt = ownedCounts.getOrDefault("裙装", 0);
        int ownedDress = ownedCounts.getOrDefault("连体装", 0);
        int ownedShoes = ownedCounts.getOrDefault("鞋履", 0);
        boolean ownedSeparates = ownedTop > 0 && (ownedPants > 0 || ownedSkirt > 0);
        boolean ownedOnePiece = ownedDress > 0;
        if (ownedShoes == 0 || (!ownedSeparates && !ownedOnePiece)) {
            List<String> missing = new ArrayList<>();
            if (!ownedSeparates && !ownedOnePiece) {
                if (ownedTop == 0) {
                    missing.add("上装");
                }
                if (ownedPants == 0 && ownedSkirt == 0) {
                    missing.add("裤装");
                    missing.add("裙装");
                } else {
                    if (ownedPants == 0) {
                        missing.add("裤装");
                    }
                    if (ownedSkirt == 0) {
                        missing.add("裙装");
                    }
                }
                if (ownedDress == 0) {
                    missing.add("连体装");
                }
            }
            if (ownedShoes == 0) {
                missing.add("鞋履");
            }
            data.put("reason", "WARDROBE_INCOMPLETE");
            data.put("missingCategories", missing);
            String msg = "衣橱中还缺" + String.join("、", missing)
                    + "。一套基本搭配需要上装搭配裤装或裙装、或连体装，再加鞋履，请先到衣橱补充。";
            return new BizException(ErrorCode.INPUT_INVALID, msg, data);
        }

        List<ItemInfo> tops = ctx.byCategory.getOrDefault("上装", List.of());
        List<ItemInfo> pants = ctx.byCategory.getOrDefault("裤装", List.of());
        List<ItemInfo> skirts = ctx.byCategory.getOrDefault("裙装", List.of());
        List<ItemInfo> dresses = ctx.byCategory.getOrDefault("连体装", List.of());
        List<ItemInfo> shoes = ctx.byCategory.getOrDefault("鞋履", List.of());
        boolean filteredSeparates = !tops.isEmpty() && !(pants.isEmpty() && skirts.isEmpty());
        boolean filteredOnePiece = !dresses.isEmpty();
        List<String> unavailable = new ArrayList<>();
        if (ownedSeparates && !filteredSeparates) {
            if (ownedTop > 0 && tops.isEmpty()) {
                unavailable.add("上装");
            }
            if (ownedPants > 0 && pants.isEmpty()) {
                unavailable.add("裤装");
            }
            if (ownedSkirt > 0 && skirts.isEmpty()) {
                unavailable.add("裙装");
            }
        }
        if (ownedOnePiece && !filteredOnePiece) {
            unavailable.add("连体装");
        }
        if (ownedShoes > 0 && shoes.isEmpty()) {
            unavailable.add("鞋履");
        }
        String season = seasonLabel(ctx.temp);
        data.put("season", season);
        data.put("minTempC", normalizeTemp(weather.getMinTempC()));
        data.put("occasion", occasion);
        if (!unavailable.isEmpty()) {
            data.put("reason", "NO_MATCHING_ITEMS");
            data.put("unavailableCategories", unavailable);
            List<String> details = new ArrayList<>();
            for (ClothingItem ci : ownedItems) {
                TagOption cat = tags.get(ci.getCategory());
                TagOption sub = tags.get(ci.getSubcategory());
                if (cat == null || sub == null || !unavailable.contains(cat.getValue())) {
                    continue;
                }
                TagOption color = tags.get(ci.getPrimaryColor());
                String label = (color == null ? "" : color.getValue()) + sub.getValue();
                String why = filterReason(ci, cat.getValue(), sub.getValue(), ctx);
                if (why != null) {
                    details.add(label + "（" + why + "）");
                }
            }
            StringBuilder msg = new StringBuilder("当前最低气温 ").append(plain(weather.getMinTempC()))
                    .append(" ℃（按").append(season).append("筛选），没有适合当前天气和")
                    .append(occasion == null ? "当前场合" : occasion + "场合").append("的")
                    .append(String.join("、", unavailable)).append("。");
            if (!details.isEmpty()) {
                msg.append(String.join("、", details)).append("不符合当前条件。");
            }
            msg.append("请补充适合").append(season).append("的").append(String.join("、", unavailable))
                    .append("，或调整天气或场合。");
            return new BizException(ErrorCode.INPUT_INVALID, msg.toString(), data);
        }
        data.put("reason", "ALL_COMBINATIONS_REJECTED");
        return new BizException(ErrorCode.INPUT_INVALID,
                "符合当前天气和场合的搭配都已被你拒绝，请到反馈管理中撤销后再试。", data);
    }

    private static String filterReason(ClothingItem ci, String category, String sub, EngineContext ctx) {
        if (ctx.excluded.contains(ci.getItemId())) {
            return "已被排除";
        }
        int mask = ci.getSeasonMask() == null ? 0 : ci.getSeasonMask();
        if ((mask & seasonMaskForTemp(ctx.temp)) == 0) {
            return "仅适合" + seasonsLabel(mask);
        }
        if (!tempAllowed(sub, ctx.temp)) {
            double[] r = tempRange(sub);
            if (r[0] > -100 && r[1] < 100) {
                return "适用 " + boundText(r[0]) + "~" + boundText(r[1]) + " ℃";
            }
            if (r[0] > -100) {
                return "适用 " + boundText(r[0]) + " ℃以上";
            }
            if (r[1] < 100) {
                return "适用 " + boundText(r[1]) + " ℃以下";
            }
        }
        if (!occasionOk(category, sub, ctx.occasion)) {
            return "不适合" + ctx.occasion + "场合";
        }
        return null;
    }

    private static String seasonLabel(double temp) {
        if (temp >= 26) {
            return "夏季";
        }
        if (temp >= 18) {
            return "春夏秋";
        }
        if (temp >= 10) {
            return "春秋冬";
        }
        return "冬季";
    }

    private static String seasonsLabel(int mask) {
        if (mask == 0) {
            return "未填写季节";
        }
        StringBuilder sb = new StringBuilder();
        if ((mask & 1) != 0) {
            sb.append("春");
        }
        if ((mask & 2) != 0) {
            sb.append("夏");
        }
        if ((mask & 4) != 0) {
            sb.append("秋");
        }
        if ((mask & 8) != 0) {
            sb.append("冬");
        }
        return sb.toString();
    }

    private static String boundText(double v) {
        return new BigDecimal(String.valueOf(v)).stripTrailingZeros().toPlainString();
    }

    // ==================== 转换与辅助 ====================

    private Recommendation requireOwnedRecommendation(int recommendationId) {
        Recommendation rec = recommendationMapper.selectById(recommendationId);
        if (rec == null) {
            throw BizException.notFound("推荐不存在");
        }
        if (!Objects.equals(rec.getOwnerId(), uid())) {
            throw BizException.forbidden();
        }
        return rec;
    }

    private Recommendation findByRequestId(int userId, String requestId) {
        return recommendationMapper.selectOne(Wrappers.<Recommendation>lambdaQuery()
                .eq(Recommendation::getOwnerId, userId).eq(Recommendation::getRequestId, requestId)
                .last("LIMIT 1"));
    }

    private BizException conflict(Recommendation rec) {
        return new BizException(ErrorCode.VERSION_CONFLICT, "当前搭配已在其他端更新，请刷新后重试",
                Map.of("latest", toRecommendationVO(rec)));
    }

    private List<RecommendationItem> currentItems(int recommendationId) {
        return recommendationMapper.selectItems(recommendationId, ROLE_CURRENT);
    }

    private static List<Integer> itemIds(List<RecommendationItem> items) {
        List<Integer> ids = new ArrayList<>();
        for (RecommendationItem ri : items) {
            ids.add(ri.getItemId());
        }
        return ids;
    }

    private static String keyOf(List<Integer> ids) {
        return ids.stream().distinct().sorted().map(String::valueOf).collect(Collectors.joining(","));
    }

    private static boolean sameIds(List<Integer> a, List<Integer> b) {
        Set<Integer> sa = new LinkedHashSet<>(a);
        sa.remove(null);
        Set<Integer> sb = new LinkedHashSet<>(b);
        sb.remove(null);
        return sa.equals(sb);
    }

    private static String requireRequestId(String requestId) {
        String id = trimToNull(requestId);
        if (id == null) {
            throw BizException.input("requestId", "请求标识不能为空");
        }
        if (id.length() > 64) {
            throw BizException.input("requestId", "请求标识不能超过64个字符");
        }
        return id;
    }

    private static String trimToNull(String s) {
        if (s == null) {
            return null;
        }
        String t = s.trim();
        return t.isEmpty() ? null : t;
    }

    private WeatherVO toWeatherVO(Weather w) {
        City city = cityMapper.selectById(w.getCityId());
        List<String> attributions = JsonUtil.toStringList(w.getAttributions());
        return new WeatherVO(w.getSnapshotId(), w.getCityId(), city == null ? null : city.getName(), w.getWeatherDate(),
                normalizeTemp(w.getMinTempC()), w.getPhenomenon(), w.getSource(), w.getDataAt(), attributions);
    }

    private static BigDecimal normalizeTemp(BigDecimal v) {
        return v == null ? null : new BigDecimal(v.stripTrailingZeros().toPlainString());
    }

    private RecommendationVO toRecommendationVO(Recommendation rec) {
        Map<Integer, TagOption> tags = tagMap();
        Weather weather = weatherMapper.selectById(rec.getSnapshotId());
        List<RecItemVO> items = new ArrayList<>();
        for (RecommendationItem ri : currentItems(rec.getRecommendationId())) {
            ClothingItem ci = clothingItemMapper.selectById(ri.getItemId());
            String category = ci == null ? null : tagValue(tags, ci.getCategory());
            items.add(new RecItemVO(ri.getItemId(), category, ri.getItemLabel(), thumbnailUrl(ri.getItemId())));
        }
        return new RecommendationVO(rec.getRecommendationId(), rec.getOccasion(), rec.getStatus(), rec.getGeneratedAt(),
                rec.getDisplayedAt(), weather == null ? null : toWeatherVO(weather), items, rec.getReason());
    }

    private RecItemVO toRecItemVO(int itemId, String category, String label, Map<Integer, TagOption> tags) {
        return new RecItemVO(itemId, category, label, thumbnailUrl(itemId));
    }

    private String thumbnailUrl(int itemId) {
        ClothingItem ci = clothingItemMapper.selectById(itemId);
        if (ci == null || ci.getPhotoId() == null) {
            return null;
        }
        if (ci.getStatus() == null || ci.getStatus() == Constants.ITEM_STATUS_DELETED) {
            return null;
        }
        Photo photo = photoMapper.selectById(ci.getPhotoId());
        if (photo == null || photo.getStatus() == null || photo.getStatus() == Constants.PHOTO_STATUS_CLEANING) {
            return null;
        }
        return storage.signedUrl(photo.getThumbnailKey(), props.getAccessUrlTtlSeconds());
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

    private static String plain(BigDecimal v) {
        if (v == null) {
            return "0";
        }
        return new BigDecimal(v.stripTrailingZeros().toPlainString()).toPlainString();
    }
}
