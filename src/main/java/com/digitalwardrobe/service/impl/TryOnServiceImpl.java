package com.digitalwardrobe.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.digitalwardrobe.client.ClothingClient;
import com.digitalwardrobe.client.RecommendClient;
import com.digitalwardrobe.common.BizException;
import com.digitalwardrobe.common.Constants;
import com.digitalwardrobe.common.ErrorCode;
import com.digitalwardrobe.common.ImageUtil;
import com.digitalwardrobe.common.JsonUtil;
import com.digitalwardrobe.common.UserContextHolder;
import com.digitalwardrobe.common.UserContextHolder.SessionUser;
import com.digitalwardrobe.config.AppProperties;
import com.digitalwardrobe.dto.ClothingDtos.AvailableVO;
import com.digitalwardrobe.dto.RecommendDtos.RecommendItemsVO;
import com.digitalwardrobe.dto.TryOnDtos.BodyProfileVO;
import com.digitalwardrobe.dto.TryOnDtos.HistoryDetailVO;
import com.digitalwardrobe.dto.TryOnDtos.HistoryItemVO;
import com.digitalwardrobe.dto.TryOnDtos.HistoryListVO;
import com.digitalwardrobe.dto.TryOnDtos.OutfitDetailVO;
import com.digitalwardrobe.dto.TryOnDtos.OutfitRequest;
import com.digitalwardrobe.dto.TryOnDtos.OutfitVO;
import com.digitalwardrobe.dto.TryOnDtos.SnapshotItemVO;
import com.digitalwardrobe.dto.TryOnDtos.SnapshotVO;
import com.digitalwardrobe.dto.TryOnDtos.TryOnCreateRequest;
import com.digitalwardrobe.dto.TryOnDtos.TryOnQueryVO;
import com.digitalwardrobe.dto.TryOnDtos.TryOnTaskVO;
import com.digitalwardrobe.entity.BodyProfile;
import com.digitalwardrobe.entity.ClothingItem;
import com.digitalwardrobe.entity.Outfit;
import com.digitalwardrobe.entity.OutfitItem;
import com.digitalwardrobe.entity.Photo;
import com.digitalwardrobe.entity.TagOption;
import com.digitalwardrobe.entity.TryOnRecord;
import com.digitalwardrobe.external.TryOnClient;
import com.digitalwardrobe.mapper.BodyProfileMapper;
import com.digitalwardrobe.mapper.ClothingItemMapper;
import com.digitalwardrobe.mapper.OutfitMapper;
import com.digitalwardrobe.mapper.PhotoMapper;
import com.digitalwardrobe.mapper.TagOptionMapper;
import com.digitalwardrobe.mapper.TryOnRecordMapper;
import com.digitalwardrobe.service.TryOnService;
import com.digitalwardrobe.storage.ObjectStorage;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClient;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.net.URI;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 模拟试穿子系统业务实现（对应详细设计 4.4.7 TryOnServiceImpl）。
 * <p>
 * 覆盖人体档案、试穿任务生命周期（待提交 → 生成中 → 状态待确认 / 待保存 → 已成功 / 已失败 / 结果拒绝）、
 * 试穿历史与搭配方案管理。按概要设计 2.5.4 方案 A：上游百炼为同步生成接口，提交时由适配层生成本地任务号写入
 * external_task_id 并立即返回“生成中”，后台线程调用同步接口并回写本地任务状态；25 秒未返回先置“状态待确认”，
 * 迟到响应只回填仍处于非终态的记录，不覆盖已成功、已失败、结果拒绝等终态；查询接口只读本地任务状态，
 * 不请求上游、不自动重提；保存失败保留“待保存”并只重试转存原结果。
 */
@Service
public class TryOnServiceImpl implements TryOnService {
    private static final Logger log = LoggerFactory.getLogger(TryOnServiceImpl.class);
    private static final int HISTORY_PAGE_SIZE = 20;
    private static final long MAX_RESULT_BYTES = 20L * 1024 * 1024;
    private static final int MAX_IMAGE_SIDE = 8192;
    /** 上游同步调用软超时：超过 25 秒未返回先把记录置为“状态待确认”，不自动重提。 */
    private static final long SOFT_TIMEOUT_SECONDS = 25;
    private static final String CODE_TRYON_FAILED = "TRYON_FAILED";
    private static final String CODE_TRYON_TIMEOUT = "TRYON_TIMEOUT";
    private static final String CODE_TRYON_BUSY = "TRYON_BUSY";
    private static final String CODE_RESULT_INVALID = "RESULT_INVALID";
    private static final int WORKER_THREADS = 4;
    /** 后台生成队列容量：线程与排队都满时直接置为已失败（TRYON_BUSY），避免任务无限堆积。 */
    private static final int WORKER_QUEUE_CAPACITY = 16;
    private static final int SAVE_LOCK_STRIPES = 32;

    private static final String STATUS_PENDING_SUBMIT = "待提交";
    private static final String STATUS_GENERATING = "生成中";
    private static final String STATUS_CONFIRMING = "状态待确认";
    private static final String STATUS_WAIT_SAVE = "待保存";
    private static final String STATUS_SUCCESS = "已成功";
    private static final String STATUS_FAILED = "已失败";
    private static final String STATUS_RESULT_REJECTED = "结果拒绝";

    private static final List<String> SLOT_ORDER = List.of("外套", "上装", "裤装", "裙装", "连体装",
            "套装与专用服装", "家居服", "鞋履", "配饰");
    private static final String DEFAULT_TASK_NAME = "自选搭配";

    private final BodyProfileMapper bodyProfileMapper;
    private final OutfitMapper outfitMapper;
    private final TryOnRecordMapper tryOnRecordMapper;
    private final ClothingClient clothingClient;
    private final RecommendClient recommendClient;
    private final TryOnClient tryOnClient;
    private final ClothingItemMapper clothingItemMapper;
    private final TagOptionMapper tagOptionMapper;
    private final PhotoMapper photoMapper;
    private final ObjectStorage storage;
    private final AppProperties props;
    private final RestClient downloadClient;
    private final ExecutorService tryOnExecutor;
    private final ScheduledExecutorService tryOnTimeoutScheduler;
    /** 后台生成成功但转存失败时保留原结果地址，供“待保存”重试时只重试转存原结果（不请求上游）。 */
    private final Map<Integer, String> pendingResultUrls = new ConcurrentHashMap<>();
    /** 按记录分片的保存锁：同一记录的保存与重试串行执行。 */
    private final Object[] saveLocks = new Object[SAVE_LOCK_STRIPES];
    /** 开发联调：stub://flaky/ 结果地址的下载尝试次数。 */
    private final Map<String, Integer> flakyStubAttempts = new ConcurrentHashMap<>();

    public TryOnServiceImpl(BodyProfileMapper bodyProfileMapper, OutfitMapper outfitMapper,
                            TryOnRecordMapper tryOnRecordMapper, ClothingClient clothingClient,
                            RecommendClient recommendClient, TryOnClient tryOnClient,
                            ClothingItemMapper clothingItemMapper, TagOptionMapper tagOptionMapper,
                            PhotoMapper photoMapper, ObjectStorage storage, AppProperties props) {
        this.bodyProfileMapper = bodyProfileMapper;
        this.outfitMapper = outfitMapper;
        this.tryOnRecordMapper = tryOnRecordMapper;
        this.clothingClient = clothingClient;
        this.recommendClient = recommendClient;
        this.tryOnClient = tryOnClient;
        this.clothingItemMapper = clothingItemMapper;
        this.tagOptionMapper = tagOptionMapper;
        this.photoMapper = photoMapper;
        this.storage = storage;
        this.props = props;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(5));
        factory.setReadTimeout(Duration.ofSeconds(15));
        this.downloadClient = RestClient.builder().requestFactory(factory).build();
        AtomicInteger workerSeq = new AtomicInteger();
        this.tryOnExecutor = new ThreadPoolExecutor(WORKER_THREADS, WORKER_THREADS, 60L, TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(WORKER_QUEUE_CAPACITY), r -> {
            Thread t = new Thread(r, "tryon-worker-" + workerSeq.incrementAndGet());
            t.setDaemon(true);
            return t;
        }, new ThreadPoolExecutor.AbortPolicy());
        this.tryOnTimeoutScheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "tryon-timeout");
            t.setDaemon(true);
            return t;
        });
        for (int i = 0; i < saveLocks.length; i++) {
            saveLocks[i] = new Object();
        }
    }

    @PreDestroy
    public void shutdown() {
        tryOnTimeoutScheduler.shutdownNow();
        tryOnExecutor.shutdownNow();
    }

    private int uid() {
        return UserContextHolder.getUserId();
    }

    private static LocalDateTime now() {
        return LocalDateTime.now().withNano(0);
    }

    // ==================== （1）获取人体档案 ====================

    @Override
    public BodyProfileVO getProfile() {
        BodyProfile profile = findProfile(uid());
        return profile == null ? null : toProfileVO(profile);
    }

    // ==================== （2）建立人体档案 ====================

    @Override
    @Transactional
    public BodyProfileVO createProfile(int photoId) {
        int userId = uid();
        if (findProfile(userId) != null) {
            throw BizException.input("photoId", "已有人体档案，请更换照片");
        }
        Photo photo = requireBodyPhoto(photoId, userId);
        LocalDateTime now = now();
        BodyProfile profile = new BodyProfile();
        profile.setUserId(userId);
        profile.setPhotoId(photoId);
        profile.setVersion(1);
        profile.setUpdatedAt(now);
        try {
            bodyProfileMapper.insert(profile);
        } catch (DuplicateKeyException e) {
            throw BizException.input("photoId", "已有人体档案，请更换照片");
        }
        markPhotoSaved(photo);
        log.info("建立人体档案 userId={} profileId={} photoId={}", userId, profile.getProfileId(), photoId);
        return toProfileVO(profile);
    }

    // ==================== （3）修改人体档案 ====================

    @Override
    @Transactional
    public BodyProfileVO updateProfile(int photoId, int version) {
        int userId = uid();
        BodyProfile profile = findProfile(userId);
        if (profile == null) {
            throw BizException.input("photoId", "尚未建立人体档案，请先建立档案");
        }
        if (profile.getVersion() == null || profile.getVersion() != version) {
            throw profileConflict(profile);
        }
        Photo photo = requireBodyPhoto(photoId, userId);
        if (Objects.equals(profile.getPhotoId(), photoId)) {
            throw BizException.input("photoId", "新照片与当前人体照片相同，请更换照片");
        }
        Integer oldPhotoId = profile.getPhotoId();
        LocalDateTime now = now();
        int rows = bodyProfileMapper.updatePhoto(profile.getProfileId(), userId, photoId, version, now);
        if (rows == 0) {
            BodyProfile latest = findProfile(userId);
            throw latest == null ? BizException.input("photoId", "人体档案已删除，请重新建立档案") : profileConflict(latest);
        }
        markPhotoSaved(photo);
        releasePhotoQuietly(oldPhotoId, "profile:" + profile.getProfileId() + ":" + version);
        profile.setPhotoId(photoId);
        profile.setVersion(version + 1);
        profile.setUpdatedAt(now);
        log.info("修改人体档案 userId={} profileId={} photoId={} version={}", userId, profile.getProfileId(), photoId,
                profile.getVersion());
        return toProfileVO(profile);
    }

    // ==================== （4）删除人体档案 ====================

    @Override
    @Transactional
    public boolean deleteProfile(int version) {
        int userId = uid();
        BodyProfile profile = findProfile(userId);
        if (profile == null) {
            throw BizException.input("version", "尚未建立人体档案");
        }
        if (profile.getVersion() == null || profile.getVersion() != version) {
            throw profileConflict(profile);
        }
        int profileId = profile.getProfileId();
        Integer oldPhotoId = profile.getPhotoId();
        // 历史试穿记录保留快照，来源档案置空
        tryOnRecordMapper.clearProfileRef(profileId);
        int rows = bodyProfileMapper.deleteByVersion(profileId, userId, version);
        if (rows == 0) {
            BodyProfile latest = findProfile(userId);
            if (latest != null) {
                throw profileConflict(latest);
            }
            return true;
        }
        releasePhotoQuietly(oldPhotoId, "profile:" + profileId + ":" + version);
        log.info("删除人体档案 userId={} profileId={} photoId={}", userId, profileId, oldPhotoId);
        return true;
    }

    // ==================== （5）创建试穿任务 ====================

    @Override
    public TryOnTaskVO createTask(TryOnCreateRequest request) {
        if (request == null) {
            throw BizException.input("body", "请求内容不能为空");
        }
        int userId = uid();
        String requestId = requireRequestId(request.requestId());
        if (!Boolean.TRUE.equals(request.consent())) {
            throw BizException.input("consent", "请先阅读并同意人体照片处理授权");
        }
        if (request.profileVersion() == null) {
            throw BizException.input("profileVersion", "缺少人体档案版本");
        }

        // 幂等：同号同参返回原任务，同号异参拒绝复用
        TryOnRecord existing = findByRequestId(requestId);
        if (existing != null) {
            SnapshotData snap = parseSnapshot(existing);
            if (existing.getUserId() != null && existing.getUserId() == userId
                    && sameTaskParams(existing, request, snap)) {
                log.info("试穿任务幂等命中 userId={} requestId={} recordId={} status={}", userId, requestId,
                        existing.getRecordId(), existing.getStatus());
                return new TryOnTaskVO(existing.getRecordId(), existing.getStatus());
            }
            throw BizException.input("requestId", "请求号已用于其他试穿请求，请重新提交");
        }

        BodyProfile profile = findProfile(userId);
        if (profile == null) {
            throw BizException.input("profile", "请先建立人体档案");
        }
        if (profile.getVersion() == null || !Objects.equals(profile.getVersion(), request.profileVersion())) {
            throw new BizException(ErrorCode.VERSION_CONFLICT, "人体档案已更新，请刷新后重试",
                    Map.of("latest", toProfileVO(profile)));
        }

        // 解析搭配：outfitId 与 itemIds 二选一
        Integer outfitId = request.outfitId();
        List<Integer> reqItemIds = request.itemIds();
        boolean hasItems = reqItemIds != null && reqItemIds.stream().anyMatch(Objects::nonNull);
        if (outfitId == null && !hasItems) {
            throw BizException.input("itemIds", "请选择已有搭配或衣物");
        }
        if (outfitId != null && hasItems) {
            throw BizException.input("itemIds", "搭配与衣物只能二选一");
        }
        String snapshotName;
        List<Integer> itemIds;
        if (outfitId != null) {
            Outfit outfit = outfitMapper.selectById(outfitId);
            if (outfit == null) {
                throw BizException.input("outfitId", "所选搭配不存在");
            }
            if (!Objects.equals(outfit.getUserId(), userId)) {
                throw BizException.forbidden();
            }
            List<OutfitItem> members = outfitMapper.selectItems(outfitId);
            if (members.isEmpty()) {
                throw BizException.input("outfitId", "所选搭配中暂无衣物");
            }
            itemIds = new ArrayList<>();
            for (OutfitItem m : members) {
                itemIds.add(m.getItemId());
            }
            snapshotName = outfit.getName();
        } else {
            LinkedHashSet<Integer> set = new LinkedHashSet<>();
            for (Integer id : reqItemIds) {
                if (id != null) {
                    set.add(id);
                }
            }
            itemIds = new ArrayList<>(set);
            snapshotName = normalizeTaskName(request.name());
        }

        // 校验衣物归属、可用性与搭配完整性
        List<ItemSlot> slots = validateAndBuildSlots(userId, itemIds);

        List<SnapshotItem> snapshotItems = new ArrayList<>();
        for (ItemSlot s : slots) {
            snapshotItems.add(new SnapshotItem(s.itemId(), s.label(), s.slot()));
        }
        List<Integer> orderedIds = new ArrayList<>();
        for (ItemSlot s : slots) {
            orderedIds.add(s.itemId());
        }
        SnapshotData snapshot = new SnapshotData(outfitId, snapshotName, orderedIds, snapshotItems);

        LocalDateTime createdAt = now();
        TryOnRecord rec = new TryOnRecord();
        rec.setUserId(userId);
        rec.setProfileId(profile.getProfileId());
        rec.setProfileVersion(profile.getVersion());
        rec.setOutfitId(outfitId);
        rec.setRequestId(requestId);
        rec.setExternalTaskId(null);
        rec.setStatus(STATUS_PENDING_SUBMIT);
        rec.setConsentedAt(createdAt);
        rec.setSnapshot(JsonUtil.toJson(snapshot));
        rec.setTempKey(null);
        rec.setResultPhotoId(null);
        rec.setErrorCode(null);
        rec.setCreatedAt(createdAt);
        rec.setCompletedAt(null);
        try {
            tryOnRecordMapper.insert(rec);
        } catch (DuplicateKeyException e) {
            // 并发下同号请求：回读原任务
            TryOnRecord again = findByRequestId(requestId);
            if (again != null && again.getUserId() != null && again.getUserId() == userId
                    && sameTaskParams(again, request, parseSnapshot(again))) {
                return new TryOnTaskVO(again.getRecordId(), again.getStatus());
            }
            throw BizException.input("requestId", "请求号已用于其他试穿请求，请重新提交");
        }
        log.info("创建试穿任务 userId={} recordId={} requestId={} outfitId={} items={}", userId, rec.getRecordId(),
                requestId, outfitId, orderedIds);

        // 组装外部请求：人体照与衣物图临时地址（本地存储为带签名地址，有效期 30 分钟，后台线程立即读取）
        String personUrl = clothingClient.getPhotoAccess(profile.getPhotoId(), "人体照片").url();
        List<TryOnClient.Garment> garments = new ArrayList<>();
        for (ItemSlot s : slots) {
            if ("配饰".equals(s.slot())) {
                continue;
            }
            String garmentUrl = clothingClient.getItemPhotoAccess(s.itemId()).url();
            garments.add(new TryOnClient.Garment(s.slot(), garmentUrl, s.itemId()));
        }

        // 方案 A：适配层生成本地任务号写入 external_task_id，提交立即返回“生成中”；上游同步调用交给后台线程池
        String taskId = tryOnClient.newTaskId(requestId);
        if (taskId == null || taskId.isBlank()) {
            taskId = "dw-" + java.util.UUID.randomUUID().toString().replace("-", "");
        }
        if (taskId.length() > 96) {
            taskId = taskId.substring(0, 96);
        }
        int rows = tryOnRecordMapper.transition(rec.getRecordId(), STATUS_PENDING_SUBMIT, STATUS_GENERATING, taskId, null, null);
        rec.setExternalTaskId(taskId);
        rec.setStatus(STATUS_GENERATING);
        log.info("试穿任务已提交 userId={} recordId={} externalTaskId={}", userId, rec.getRecordId(), taskId);
        if (rows == 0) {
            TryOnRecord latest = tryOnRecordMapper.selectById(rec.getRecordId());
            return new TryOnTaskVO(rec.getRecordId(), latest == null ? rec.getStatus() : latest.getStatus());
        }
        TryOnClient.TryOnSubmit submit = new TryOnClient.TryOnSubmit(requestId, personUrl, garments);
        if (!dispatchBackground(rec.getRecordId(), submit)) {
            // 后台队列已满：按生成失败处理，允许用户重新发起新任务
            LocalDateTime completedAt = now();
            tryOnRecordMapper.markFailedFromActive(rec.getRecordId(), CODE_TRYON_BUSY, completedAt);
            log.warn("试穿后台队列已满，置为已失败 recordId={} error={}", rec.getRecordId(), CODE_TRYON_BUSY);
            return new TryOnTaskVO(rec.getRecordId(), STATUS_FAILED);
        }
        return new TryOnTaskVO(rec.getRecordId(), STATUS_GENERATING);
    }

    // ==================== （6）查询试穿任务 ====================

    @Override
    public TryOnQueryVO queryTask(int recordId) {
        TryOnRecord rec = requireOwnedRecord(recordId);
        String status = rec.getStatus() == null ? "" : rec.getStatus();
        if (STATUS_WAIT_SAVE.equals(status)) {
            // 保存失败仅重试保存原结果（已转存的临时文件或内存中保留的原结果地址），不请求上游
            boolean saved = savePendingWithContext(rec, pendingResultUrls.get(recordId));
            if (!saved && STATUS_WAIT_SAVE.equals(rec.getStatus())) {
                throw saveFailed(rec);
            }
            return toQueryVO(rec);
        }
        // 生成中 / 状态待确认 / 已成功 / 已失败 / 结果拒绝 / 待提交：只返回本地任务状态，不请求上游、不自动重提
        return toQueryVO(rec);
    }

    // ==================== 方案 A 后台生成与结果回写 ====================

    /**
     * 提交后台任务并立即返回：线程池调用上游同步接口；25 秒未返回先把记录从“生成中”置为“状态待确认”；
     * 迟到结果只回填仍处于非终态（生成中 / 状态待确认）的记录，已成功、已失败、结果拒绝等终态不被覆盖。
     *
     * @return 是否已成功交给后台线程池（队列已满返回 false）
     */
    private boolean dispatchBackground(int recordId, TryOnClient.TryOnSubmit submit) {
        ScheduledFuture<?> timeoutFuture;
        try {
            timeoutFuture = tryOnTimeoutScheduler.schedule(() -> markConfirmingQuietly(recordId),
                    SOFT_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (Exception e) {
            log.warn("试穿超时调度失败 recordId={}: {}", recordId, e.getMessage());
            timeoutFuture = null;
        }
        final ScheduledFuture<?> timeoutRef = timeoutFuture;
        try {
            tryOnExecutor.submit(() -> {
                TryOnClient.TryOnTaskState state;
                try {
                    state = tryOnClient.generate(submit);
                } catch (Exception e) {
                    log.warn("试穿生成调用异常 recordId={}: {}", recordId, e.getMessage());
                    state = new TryOnClient.TryOnTaskState("FAILED", null, CODE_TRYON_FAILED);
                } finally {
                    if (timeoutRef != null) {
                        timeoutRef.cancel(false);
                    }
                }
                handleGenerateResult(recordId, state);
            });
            return true;
        } catch (RejectedExecutionException e) {
            if (timeoutRef != null) {
                timeoutRef.cancel(false);
            }
            return false;
        }
    }

    private void markConfirmingQuietly(int recordId) {
        try {
            int rows = tryOnRecordMapper.markConfirming(recordId, CODE_TRYON_TIMEOUT);
            if (rows > 0) {
                log.warn("试穿生成超过 {} 秒未返回，进入状态待确认 recordId={}（不自动重提，等待迟到结果或确认失败）",
                        SOFT_TIMEOUT_SECONDS, recordId);
            }
        } catch (Exception e) {
            log.warn("试穿任务置状态待确认失败 recordId={}: {}", recordId, e.getMessage());
        }
    }

    /**
     * 后台同步调用结果回写：成功先转待保存并立即校验、下载转存；失败置为已失败并写入映射后的错误码。
     * 所有状态迁移都带原状态条件，迟到响应不会覆盖已成功、已失败、结果拒绝等终态。
     */
    private void handleGenerateResult(int recordId, TryOnClient.TryOnTaskState state) {
        if (state == null || state.status() == null) {
            failActive(recordId, CODE_TRYON_FAILED);
            return;
        }
        String st = state.status().trim().toUpperCase(Locale.ROOT);
        if ("SUCCEEDED".equals(st)) {
            String resultUrl = state.resultUrl();
            if (resultUrl == null || resultUrl.isBlank()) {
                failActive(recordId, "TRYON_RESULT_MISSING");
                return;
            }
            int rows = tryOnRecordMapper.markWaitSaveFromActive(recordId);
            if (rows == 0) {
                log.info("试穿结果迟到或任务已进入终态，忽略回填 recordId={}", recordId);
                return;
            }
            pendingResultUrls.put(recordId, resultUrl);
            TryOnRecord rec = tryOnRecordMapper.selectById(recordId);
            if (rec == null) {
                pendingResultUrls.remove(recordId);
                return;
            }
            boolean saved = savePendingWithContext(rec, resultUrl);
            if (saved) {
                log.info("试穿后台任务完成 recordId={} status={}", recordId, rec.getStatus());
            } else if (!STATUS_WAIT_SAVE.equals(rec.getStatus())) {
                pendingResultUrls.remove(recordId);
                log.info("试穿后台任务结束 recordId={} status={}", recordId, rec.getStatus());
            } else {
                log.warn("试穿结果暂存失败，保留待保存等待重试 recordId={}", recordId);
            }
            return;
        }
        if ("FAILED".equals(st)) {
            failActive(recordId, code(state.errorCode(), CODE_TRYON_FAILED));
            return;
        }
        // 同步接口不返回 PENDING / RUNNING；未知状态保持原状态，由 25 秒超时进入状态待确认
        log.warn("试穿同步接口返回未知状态 recordId={} status={}", recordId, st);
    }

    /** 从非终态（生成中 / 状态待确认）置为已失败并写入 completed_at；若记录已是终态则忽略（迟到响应保护）。 */
    private void failActive(int recordId, String errorCode) {
        String code = code(errorCode, CODE_TRYON_FAILED);
        LocalDateTime completedAt = now();
        int rows = tryOnRecordMapper.markFailedFromActive(recordId, code, completedAt);
        if (rows > 0) {
            pendingResultUrls.remove(recordId);
            log.info("试穿任务已失败 recordId={} error={}", recordId, code);
        } else {
            log.info("试穿失败结果迟到或任务已进入终态，忽略 recordId={} error={}", recordId, code);
        }
    }

    /**
     * 后台线程没有请求上下文，登记结果照片需要记录所属用户；保存逻辑内部统一补齐并在结束后清理。
     */
    private boolean savePendingWithContext(TryOnRecord rec, String resultUrlHint) {
        SessionUser prev = UserContextHolder.get();
        boolean changed = false;
        if (rec.getUserId() != null && (prev == null || prev.userId() != rec.getUserId())) {
            UserContextHolder.set(new SessionUser(rec.getUserId(), 0, null, null));
            changed = true;
        }
        try {
            return savePending(rec, resultUrlHint);
        } finally {
            if (changed) {
                UserContextHolder.clear();
            }
        }
    }

    /**
     * 待保存任务：校验并转存结果图，登记结果照片并置为已成功。
     * 转存/登记失败时保持待保存；内容校验不通过置为结果拒绝。
     * 同一记录的保存与重试串行执行，避免并发重复登记；重试只使用原结果地址或已转存的临时文件，不请求上游。
     *
     * @param resultUrlHint 原结果图地址（后台生成成功时保留在内存中，供转存失败后重试原结果）
     * @return 是否已成功
     */
    private boolean savePending(TryOnRecord rec, String resultUrlHint) {
        int recordId = rec.getRecordId();
        synchronized (saveLocks[Math.floorMod(recordId, saveLocks.length)]) {
            TryOnRecord current = tryOnRecordMapper.selectById(recordId);
            if (current == null) {
                return false;
            }
            if (!STATUS_WAIT_SAVE.equals(current.getStatus())) {
                copyState(current, rec);
                return STATUS_SUCCESS.equals(current.getStatus());
            }
            String tempKey = current.getTempKey();
            boolean stored = tempKey != null && !tempKey.isBlank() && storage.exists(tempKey);
            if (!stored) {
                String resultUrl = resultUrlHint;
                if (resultUrl == null || resultUrl.isBlank()) {
                    resultUrl = pendingResultUrls.get(recordId);
                }
                if (resultUrl == null || resultUrl.isBlank()) {
                    log.warn("缺少待保存试穿结果的原结果地址 recordId={}", recordId);
                    return false;
                }
                byte[] bytes;
                try {
                    bytes = fetchResultBytes(current, resultUrl);
                } catch (Exception e) {
                    log.warn("下载试穿结果失败 recordId={}: {}", recordId, e.getMessage());
                    return false;
                }
                if (!isValidResultImage(bytes)) {
                    LocalDateTime completedAt = now();
                    int rows = tryOnRecordMapper.transitionWithTempKey(recordId, STATUS_WAIT_SAVE,
                            STATUS_RESULT_REJECTED, null, CODE_RESULT_INVALID, completedAt);
                    if (rows > 0) {
                        current.setStatus(STATUS_RESULT_REJECTED);
                        current.setTempKey(null);
                        current.setErrorCode(CODE_RESULT_INVALID);
                        current.setCompletedAt(completedAt);
                    }
                    pendingResultUrls.remove(recordId);
                    copyState(current, rec);
                    log.info("试穿结果校验不通过 recordId={}", recordId);
                    return false;
                }
                boolean png = bytes.length >= 4 && (bytes[0] & 0xFF) == 0x89 && bytes[1] == 'P';
                // 带扩展名保存临时文件，结果照片访问地址按扩展名返回正确的 Content-Type
                String key = "checked/" + recordId + (png ? ".png" : ".jpg");
                try {
                    storage.put(key, bytes, contentTypeOf(bytes));
                } catch (Exception e) {
                    log.warn("保存试穿结果临时文件失败 recordId={}: {}", recordId, e.getMessage());
                    return false;
                }
                int rows = tryOnRecordMapper.transitionWithTempKey(recordId, STATUS_WAIT_SAVE, STATUS_WAIT_SAVE, key,
                        null, null);
                if (rows == 0) {
                    TryOnRecord latest = tryOnRecordMapper.selectById(recordId);
                    if (latest != null) {
                        copyState(latest, rec);
                    }
                    return false;
                }
                current.setTempKey(key);
                tempKey = key;
            }
            try {
                int photoId = clothingClient.registerResult(current.getRequestId(), tempKey);
                LocalDateTime completedAt = now();
                int rows = tryOnRecordMapper.transitionWithResult(recordId, STATUS_WAIT_SAVE, STATUS_SUCCESS, photoId,
                        completedAt);
                if (rows > 0) {
                    current.setStatus(STATUS_SUCCESS);
                    current.setResultPhotoId(photoId);
                    current.setTempKey(null);
                    current.setErrorCode(null);
                    current.setCompletedAt(completedAt);
                    pendingResultUrls.remove(recordId);
                    copyState(current, rec);
                    log.info("试穿成功 recordId={} resultPhotoId={}", recordId, photoId);
                    return true;
                }
                TryOnRecord latest = tryOnRecordMapper.selectById(recordId);
                if (latest != null) {
                    copyState(latest, rec);
                    return STATUS_SUCCESS.equals(latest.getStatus());
                }
                return false;
            } catch (Exception e) {
                log.warn("登记试穿结果图失败 recordId={}: {}", recordId, e.getMessage());
                return false;
            }
        }
    }

    private static void copyState(TryOnRecord from, TryOnRecord to) {
        to.setStatus(from.getStatus());
        to.setTempKey(from.getTempKey());
        to.setResultPhotoId(from.getResultPhotoId());
        to.setErrorCode(from.getErrorCode());
        to.setCompletedAt(from.getCompletedAt());
    }

    private byte[] fetchResultBytes(TryOnRecord rec, String resultUrl) {
        if (resultUrl == null || resultUrl.isBlank()) {
            throw new IllegalStateException("结果地址为空");
        }
        if (resultUrl.startsWith("stub://invalid/")) {
            // 开发联调：模拟上游返回无法解析的结果内容（触发结果拒绝）
            return "not-an-image".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        }
        if (resultUrl.startsWith("stub://flaky/")) {
            // 开发联调：模拟结果转存前两次失败（保留待保存，重试原结果），第三次成功
            int attempt = flakyStubAttempts.merge(resultUrl, 1, Integer::sum);
            if (attempt <= 2) {
                throw new IllegalStateException("模拟结果下载失败 attempt=" + attempt);
            }
        }
        if (resultUrl.startsWith("stub://")) {
            SnapshotData snap = parseSnapshot(rec);
            String name = snap.name() == null || snap.name().isBlank() ? ("#" + rec.getRecordId()) : snap.name();
            return ImageUtil.placeholderPng("试穿记录 #" + rec.getRecordId() + " · " + name);
        }
        ResponseEntity<byte[]> resp = downloadClient.get().uri(URI.create(resultUrl)).retrieve().toEntity(byte[].class);
        if (resp.getBody() == null) {
            throw new IllegalStateException("结果内容为空");
        }
        return resp.getBody();
    }

    private static boolean isValidResultImage(byte[] bytes) {
        if (bytes == null || bytes.length == 0 || bytes.length > MAX_RESULT_BYTES) {
            return false;
        }
        boolean magic = (bytes.length >= 3 && (bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xD8 && (bytes[2] & 0xFF) == 0xFF)
                || (bytes.length >= 8 && (bytes[0] & 0xFF) == 0x89 && bytes[1] == 'P' && bytes[2] == 'N' && bytes[3] == 'G');
        if (!magic) {
            return false;
        }
        try {
            BufferedImage img = ImageIO.read(new ByteArrayInputStream(bytes));
            if (img == null) {
                return false;
            }
            int w = img.getWidth();
            int h = img.getHeight();
            return w >= 1 && h >= 1 && w <= MAX_IMAGE_SIDE && h <= MAX_IMAGE_SIDE;
        } catch (Exception e) {
            return false;
        }
    }

    private static String contentTypeOf(byte[] bytes) {
        boolean png = bytes.length >= 4 && (bytes[0] & 0xFF) == 0x89 && bytes[1] == 'P' && bytes[2] == 'N' && bytes[3] == 'G';
        return png ? "image/png" : "image/jpeg";
    }

    private TryOnQueryVO toQueryVO(TryOnRecord rec) {
        String resultUrl = null;
        if (STATUS_SUCCESS.equals(rec.getStatus()) && rec.getResultPhotoId() != null) {
            resultUrl = photoUrlQuietly(rec.getResultPhotoId());
        }
        return new TryOnQueryVO(rec.getRecordId(), rec.getResultPhotoId(), rec.getCompletedAt(), rec.getStatus(),
                resultUrl);
    }

    private String photoUrlQuietly(Integer photoId) {
        if (photoId == null) {
            return null;
        }
        try {
            var access = clothingClient.getPhotoAccess(photoId, "试穿结果");
            return access == null ? null : access.url();
        } catch (Exception e) {
            log.warn("获取试穿结果图地址失败 photoId={}: {}", photoId, e.getMessage());
            return null;
        }
    }

    private BizException saveFailed(TryOnRecord rec) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("recordId", rec.getRecordId());
        data.put("status", STATUS_WAIT_SAVE);
        return new BizException(ErrorCode.TRYON_SAVE_FAILED, ErrorCode.TRYON_SAVE_FAILED_MSG, data);
    }

    // ==================== （7）试穿历史列表 ====================

    @Override
    public HistoryListVO listHistory(int cursor) {
        int userId = uid();
        int safeCursor = Math.max(cursor, 0);
        List<TryOnRecord> rows = tryOnRecordMapper.selectHistoryPage(userId, safeCursor);
        List<HistoryItemVO> items = new ArrayList<>();
        Integer nextCursor = null;
        for (int i = 0; i < rows.size(); i++) {
            if (i >= HISTORY_PAGE_SIZE) {
                nextCursor = rows.get(HISTORY_PAGE_SIZE - 1).getRecordId();
                break;
            }
            TryOnRecord r = rows.get(i);
            items.add(new HistoryItemVO(r.getRecordId(), r.getResultPhotoId(), r.getCompletedAt(),
                    photoUrlQuietly(r.getResultPhotoId())));
        }
        return new HistoryListVO(items, nextCursor);
    }

    // ==================== （8）试穿历史详情 ====================

    @Override
    public HistoryDetailVO getHistoryDetail(int recordId) {
        TryOnRecord rec = requireOwnedRecord(recordId);
        if (!STATUS_SUCCESS.equals(rec.getStatus())) {
            throw BizException.input("recordId", "该试穿记录尚未成功，暂无历史详情");
        }
        SnapshotData snap = parseSnapshot(rec);
        List<Integer> itemIds = snap.itemIds() == null ? List.of() : snap.itemIds();
        List<SnapshotItemVO> items = new ArrayList<>();
        if (snap.items() != null) {
            for (SnapshotItem si : snap.items()) {
                items.add(new SnapshotItemVO(si.itemId(), si.itemLabel(), si.category()));
            }
        }
        SnapshotVO snapshotVO = new SnapshotVO(snap.outfitId(), snap.name(), itemIds);
        return new HistoryDetailVO(rec.getRecordId(), rec.getResultPhotoId(), rec.getCompletedAt(), snapshotVO, items,
                photoUrlQuietly(rec.getResultPhotoId()));
    }

    // ==================== （9）删除试穿历史 ====================

    @Override
    @Transactional
    public boolean deleteHistory(int recordId) {
        TryOnRecord rec = requireOwnedRecord(recordId);
        if (!STATUS_SUCCESS.equals(rec.getStatus())) {
            throw BizException.input("recordId", "仅成功的试穿历史可以删除");
        }
        Integer photoId = rec.getResultPhotoId();
        tryOnRecordMapper.deleteById(recordId);
        releasePhotoQuietly(photoId, "record:" + recordId);
        log.info("删除试穿历史 userId={} recordId={} photoId={}", uid(), recordId, photoId);
        return true;
    }

    // ==================== （10）搭配列表 ====================

    @Override
    public List<OutfitVO> listOutfits() {
        int userId = uid();
        List<Outfit> outfits = outfitMapper.selectList(Wrappers.<Outfit>lambdaQuery()
                .eq(Outfit::getUserId, userId).orderByDesc(Outfit::getUpdatedAt).orderByDesc(Outfit::getOutfitId));
        List<OutfitVO> result = new ArrayList<>();
        for (Outfit o : outfits) {
            result.add(toOutfitVO(o));
        }
        return result;
    }

    // ==================== （11）新建搭配 ====================

    @Override
    @Transactional
    public OutfitVO createOutfit(OutfitRequest request) {
        if (request == null) {
            throw BizException.input("body", "请求内容不能为空");
        }
        int userId = uid();
        String name = requireOutfitName(request.name());
        ensureNameUnique(userId, name, null);
        List<ItemSlot> slots = validateAndBuildSlots(userId, request.itemIds());
        LocalDateTime now = now();
        Outfit outfit = new Outfit();
        outfit.setUserId(userId);
        outfit.setName(name);
        outfit.setRecommendationId(null);
        outfit.setCreatedAt(now);
        outfit.setUpdatedAt(now);
        try {
            outfitMapper.insert(outfit);
        } catch (DuplicateKeyException e) {
            throw BizException.input("name", "搭配名称已存在，请修改名称");
        }
        saveOutfitItems(outfit.getOutfitId(), slots);
        log.info("新建搭配 userId={} outfitId={} name={} items={}", userId, outfit.getOutfitId(), name,
                slots.stream().map(ItemSlot::itemId).toList());
        return new OutfitVO(outfit.getOutfitId(), name, slots.stream().map(ItemSlot::itemId).toList());
    }

    // ==================== （12）搭配详情 ====================

    @Override
    public OutfitDetailVO getOutfitDetail(int outfitId) {
        Outfit outfit = requireOwnedOutfit(outfitId);
        List<OutfitItem> members = outfitMapper.selectItems(outfitId);
        List<Integer> itemIds = new ArrayList<>();
        for (OutfitItem m : members) {
            itemIds.add(m.getItemId());
        }
        List<Integer> invalidIds = new ArrayList<>();
        if (!itemIds.isEmpty()) {
            AvailableVO avail = clothingClient.checkAvailable(itemIds);
            if (avail != null && avail.unavailable() != null) {
                invalidIds.addAll(avail.unavailable());
            }
        }
        return new OutfitDetailVO(outfit.getOutfitId(), outfit.getName(), itemIds, invalidIds);
    }

    // ==================== （13）修改搭配 ====================

    @Override
    @Transactional
    public OutfitVO updateOutfit(OutfitRequest request) {
        if (request == null || request.outfitId() == null) {
            throw BizException.input("outfitId", "搭配编号不能为空");
        }
        int userId = uid();
        Outfit outfit = requireOwnedOutfit(request.outfitId());
        String name = requireOutfitName(request.name());
        ensureNameUnique(userId, name, outfit.getOutfitId());
        List<ItemSlot> slots = validateAndBuildSlots(userId, request.itemIds());
        LocalDateTime now = now();
        outfit.setName(name);
        outfit.setUpdatedAt(now);
        try {
            outfitMapper.updateById(outfit);
        } catch (DuplicateKeyException e) {
            throw BizException.input("name", "搭配名称已存在，请修改名称");
        }
        outfitMapper.deleteItems(outfit.getOutfitId());
        saveOutfitItems(outfit.getOutfitId(), slots);
        log.info("修改搭配 userId={} outfitId={} name={} items={}", userId, outfit.getOutfitId(), name,
                slots.stream().map(ItemSlot::itemId).toList());
        return new OutfitVO(outfit.getOutfitId(), name, slots.stream().map(ItemSlot::itemId).toList());
    }

    // ==================== （14）删除搭配 ====================

    @Override
    @Transactional
    public boolean deleteOutfit(int outfitId) {
        Outfit outfit = requireOwnedOutfit(outfitId);
        // 历史试穿记录保留生成时快照，来源搭配置空
        tryOnRecordMapper.clearOutfitRef(outfitId);
        outfitMapper.deleteItems(outfitId);
        outfitMapper.deleteById(outfitId);
        log.info("删除搭配 userId={} outfitId={} name={}", uid(), outfitId, outfit.getName());
        return true;
    }

    // ==================== （15）从推荐保存搭配 ====================

    @Override
    @Transactional
    public OutfitVO saveFromRecommendation(OutfitRequest request) {
        if (request == null || request.recommendationId() == null) {
            throw BizException.input("recommendationId", "推荐编号不能为空");
        }
        int userId = uid();
        String name = requireOutfitName(request.name());
        ensureNameUnique(userId, name, null);
        RecommendItemsVO recItems = recommendClient.getItems(request.recommendationId());
        List<Integer> recommended = recItems == null || recItems.itemIds() == null ? List.of() : recItems.itemIds();
        if (recommended.isEmpty()) {
            throw BizException.input("recommendationId", "当前推荐暂无可保存的衣物");
        }
        List<Integer> chosen;
        if (request.itemIds() == null || request.itemIds().stream().noneMatch(Objects::nonNull)) {
            chosen = recommended;
        } else {
            LinkedHashSet<Integer> set = new LinkedHashSet<>();
            for (Integer id : request.itemIds()) {
                if (id != null) {
                    set.add(id);
                }
            }
            Set<Integer> recSet = new HashSet<>(recommended);
            for (Integer id : set) {
                if (!recSet.contains(id)) {
                    throw BizException.input("itemIds", "所选衣物不在当前推荐中，请刷新后重试");
                }
            }
            chosen = new ArrayList<>(set);
        }
        List<ItemSlot> slots = validateAndBuildSlots(userId, chosen);
        LocalDateTime now = now();
        Outfit outfit = new Outfit();
        outfit.setUserId(userId);
        outfit.setName(name);
        outfit.setRecommendationId(request.recommendationId());
        outfit.setCreatedAt(now);
        outfit.setUpdatedAt(now);
        try {
            outfitMapper.insert(outfit);
        } catch (DuplicateKeyException e) {
            throw BizException.input("name", "搭配名称已存在，请修改名称");
        }
        saveOutfitItems(outfit.getOutfitId(), slots);
        log.info("从推荐保存搭配 userId={} outfitId={} recommendationId={} name={}", userId, outfit.getOutfitId(),
                request.recommendationId(), name);
        return new OutfitVO(outfit.getOutfitId(), name, slots.stream().map(ItemSlot::itemId).toList());
    }

    // ==================== 内部辅助 ====================

    private record ItemSlot(int itemId, String slot, String label) {
    }

    private record SnapshotItem(Integer itemId, String itemLabel, String category) {
    }

    private record SnapshotData(Integer outfitId, String name, List<Integer> itemIds, List<SnapshotItem> items) {
    }

    private BodyProfile findProfile(int userId) {
        return bodyProfileMapper.selectOne(Wrappers.<BodyProfile>lambdaQuery()
                .eq(BodyProfile::getUserId, userId).last("LIMIT 1"));
    }

    private BodyProfileVO toProfileVO(BodyProfile p) {
        return new BodyProfileVO(p.getProfileId(), p.getPhotoId(), p.getVersion());
    }

    private BizException profileConflict(BodyProfile latest) {
        return new BizException(ErrorCode.VERSION_CONFLICT, "人体档案已更新，请刷新后重试",
                Map.of("latest", toProfileVO(latest)));
    }

    private Photo requireBodyPhoto(int photoId, int userId) {
        Photo photo = photoMapper.selectById(photoId);
        if (photo == null) {
            throw BizException.input("photoId", "照片不存在，请重新上传");
        }
        if (!Objects.equals(photo.getOwnerId(), userId)) {
            throw BizException.forbidden();
        }
        if (photo.getPurpose() == null || photo.getPurpose() != Constants.PHOTO_PURPOSE_BODY) {
            throw BizException.input("photoId", "仅人体照片可用于建立人体档案");
        }
        if (photo.getStatus() != null && photo.getStatus() == Constants.PHOTO_STATUS_CLEANING) {
            throw BizException.input("photoId", "照片已失效，请重新上传");
        }
        return photo;
    }

    private void markPhotoSaved(Photo photo) {
        if (photo != null && (photo.getStatus() == null || photo.getStatus() != Constants.PHOTO_STATUS_SAVED)) {
            photo.setStatus(Constants.PHOTO_STATUS_SAVED);
            photoMapper.updateById(photo);
        }
    }

    private void releasePhotoQuietly(Integer photoId, String ref) {
        if (photoId == null) {
            return;
        }
        try {
            clothingClient.releasePhoto(photoId, ref);
        } catch (Exception e) {
            log.warn("释放照片引用失败 photoId={} ref={}: {}", photoId, ref, e.getMessage());
        }
    }

    private TryOnRecord requireOwnedRecord(int recordId) {
        TryOnRecord rec = tryOnRecordMapper.selectById(recordId);
        if (rec == null) {
            throw BizException.notFound("试穿记录不存在");
        }
        if (!Objects.equals(rec.getUserId(), uid())) {
            throw BizException.forbidden();
        }
        return rec;
    }

    private Outfit requireOwnedOutfit(int outfitId) {
        Outfit outfit = outfitMapper.selectById(outfitId);
        if (outfit == null) {
            throw BizException.notFound("搭配不存在");
        }
        if (!Objects.equals(outfit.getUserId(), uid())) {
            throw BizException.forbidden();
        }
        return outfit;
    }

    private TryOnRecord findByRequestId(String requestId) {
        return tryOnRecordMapper.selectOne(Wrappers.<TryOnRecord>lambdaQuery()
                .eq(TryOnRecord::getRequestId, requestId).last("LIMIT 1"));
    }

    private static String requireRequestId(String requestId) {
        if (requestId == null || requestId.isBlank()) {
            throw BizException.input("requestId", "请求标识不能为空");
        }
        String id = requestId.trim();
        if (id.length() > 64) {
            throw BizException.input("requestId", "请求标识不能超过64个字符");
        }
        return id;
    }

    private static String normalizeTaskName(String name) {
        if (name == null || name.isBlank()) {
            return DEFAULT_TASK_NAME;
        }
        String n = name.trim();
        if (n.length() > 20) {
            throw BizException.input("name", "搭配名称不能超过20个字符");
        }
        return n;
    }

    private static boolean sameTaskParams(TryOnRecord existing, TryOnCreateRequest request, SnapshotData snap) {
        if (!Objects.equals(existing.getProfileVersion(), request.profileVersion())) {
            return false;
        }
        if (!Objects.equals(snap.outfitId(), request.outfitId())) {
            return false;
        }
        List<Integer> reqIds = new ArrayList<>();
        if (request.itemIds() != null) {
            for (Integer id : request.itemIds()) {
                if (id != null && !reqIds.contains(id)) {
                    reqIds.add(id);
                }
            }
        }
        if (snap.outfitId() != null) {
            return reqIds.isEmpty();
        }
        Set<Integer> snapIds = new HashSet<>(snap.itemIds() == null ? List.of() : snap.itemIds());
        if (!snapIds.equals(new HashSet<>(reqIds))) {
            return false;
        }
        String normName;
        if (request.name() == null || request.name().isBlank()) {
            normName = DEFAULT_TASK_NAME;
        } else {
            normName = request.name().trim();
        }
        return Objects.equals(normName, snap.name());
    }

    private SnapshotData parseSnapshot(TryOnRecord rec) {
        if (rec.getSnapshot() == null || rec.getSnapshot().isBlank()) {
            return new SnapshotData(rec.getOutfitId(), null, List.of(), List.of());
        }
        try {
            SnapshotData data = JsonUtil.fromJson(rec.getSnapshot(), SnapshotData.class);
            if (data == null) {
                return new SnapshotData(rec.getOutfitId(), null, List.of(), List.of());
            }
            return data;
        } catch (Exception e) {
            log.warn("解析试穿快照失败 recordId={}: {}", rec.getRecordId(), e.getMessage());
            return new SnapshotData(rec.getOutfitId(), null, List.of(), List.of());
        }
    }

    /**
     * 校验搭配衣物：归属、当前可用性、每类一件，搭配完整性按
     * “上装（或外套）+ 裤装/裙装”或“连体装/套装与专用服装”判定；鞋履、配饰、家居服可选。
     * 返回按部位排序的结果。
     */
    private List<ItemSlot> validateAndBuildSlots(int userId, List<Integer> rawIds) {
        if (rawIds == null || rawIds.isEmpty()) {
            throw BizException.input("itemIds", "请选择衣物");
        }
        LinkedHashSet<Integer> set = new LinkedHashSet<>();
        for (Integer id : rawIds) {
            if (id != null) {
                set.add(id);
            }
        }
        if (set.isEmpty()) {
            throw BizException.input("itemIds", "请选择衣物");
        }
        List<Integer> ids = new ArrayList<>(set);
        for (Integer id : ids) {
            ClothingItem ci = clothingItemMapper.selectById(id);
            if (ci == null) {
                throw BizException.input("itemIds", "所选衣物不存在");
            }
            if (!Objects.equals(ci.getOwnerId(), userId)) {
                throw BizException.forbidden();
            }
        }
        AvailableVO avail = clothingClient.checkAvailable(ids);
        if (avail != null && avail.unavailable() != null && !avail.unavailable().isEmpty()) {
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("field", "itemIds");
            data.put("unavailable", avail.unavailable());
            throw new BizException(ErrorCode.INPUT_INVALID, "所选衣物已失效，请重新选择", data);
        }
        Map<Integer, TagOption> tags = tagMap();
        Map<String, Integer> seen = new HashMap<>();
        List<ItemSlot> slots = new ArrayList<>();
        boolean hasUpper = false;
        boolean hasBottom = false;
        boolean hasOnePiece = false;
        for (Integer id : ids) {
            ClothingItem ci = clothingItemMapper.selectById(id);
            if (ci == null || ci.getStatus() == null || ci.getStatus() != Constants.ITEM_STATUS_NORMAL) {
                Map<String, Object> data = new LinkedHashMap<>();
                data.put("field", "itemIds");
                data.put("unavailable", List.of(id));
                throw new BizException(ErrorCode.INPUT_INVALID, "所选衣物已失效，请重新选择", data);
            }
            String slot = tagValue(tags, ci.getCategory());
            if (slot == null || !SLOT_ORDER.contains(slot)) {
                throw BizException.input("itemIds", "所选衣物品类不支持搭配");
            }
            if (seen.put(slot, id) != null) {
                Map<String, Object> data = new LinkedHashMap<>();
                data.put("field", "itemIds");
                data.put("slot", slot);
                throw new BizException(ErrorCode.INPUT_INVALID, "每个品类只能选择一件衣物：" + slot, data);
            }
            String sub = tagValue(tags, ci.getSubcategory());
            String color = tagValue(tags, ci.getPrimaryColor());
            String label = (color == null ? "" : color) + (sub == null ? "" : sub);
            if (label.isEmpty()) {
                label = slot;
            }
            slots.add(new ItemSlot(id, slot, label));
            if ("上装".equals(slot) || "外套".equals(slot)) {
                hasUpper = true;
            }
            if ("裤装".equals(slot) || "裙装".equals(slot)) {
                hasBottom = true;
            }
            if ("连体装".equals(slot) || "套装与专用服装".equals(slot)) {
                hasOnePiece = true;
            }
        }
        if (!hasOnePiece && (!hasUpper || !hasBottom)) {
            List<String> missing = new ArrayList<>();
            if (!hasUpper) {
                missing.add("上装或外套");
            }
            if (!hasBottom) {
                missing.add("裤装或裙装");
            }
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("field", "itemIds");
            data.put("missing", missing);
            throw new BizException(ErrorCode.INPUT_INVALID,
                    "搭配不完整，还需补充：" + String.join("、", missing) + "（或选择连体装/套装与专用服装）", data);
        }
        slots.sort(Comparator.comparingInt(s -> SLOT_ORDER.indexOf(s.slot())));
        return slots;
    }

    private void saveOutfitItems(int outfitId, List<ItemSlot> slots) {
        for (ItemSlot s : slots) {
            OutfitItem oi = new OutfitItem();
            oi.setOutfitId(outfitId);
            oi.setItemId(s.itemId());
            oi.setSlot(s.slot());
            outfitMapper.insertItem(oi);
        }
    }

    private OutfitVO toOutfitVO(Outfit outfit) {
        List<Integer> itemIds = new ArrayList<>();
        for (OutfitItem m : outfitMapper.selectItems(outfit.getOutfitId())) {
            itemIds.add(m.getItemId());
        }
        return new OutfitVO(outfit.getOutfitId(), outfit.getName(), itemIds);
    }

    private static String requireOutfitName(String name) {
        if (name == null || name.isBlank()) {
            throw BizException.input("name", "请填写搭配名称");
        }
        String n = name.trim();
        if (n.length() > 20) {
            throw BizException.input("name", "搭配名称不能超过20个字符");
        }
        return n;
    }

    private void ensureNameUnique(int userId, String name, Integer excludeOutfitId) {
        LambdaQueryWrapper<Outfit> wrapper = Wrappers.<Outfit>lambdaQuery()
                .eq(Outfit::getUserId, userId).eq(Outfit::getName, name);
        if (excludeOutfitId != null) {
            wrapper.ne(Outfit::getOutfitId, excludeOutfitId);
        }
        Long count = outfitMapper.selectCount(wrapper);
        if (count != null && count > 0) {
            throw BizException.input("name", "搭配名称已存在，请修改名称");
        }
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

    private static String code(String raw, String fallback) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        String c = raw.trim();
        return c.length() > 48 ? c.substring(0, 48) : c;
    }
}
