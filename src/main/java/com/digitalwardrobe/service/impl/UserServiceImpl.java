package com.digitalwardrobe.service.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.digitalwardrobe.common.BizException;
import com.digitalwardrobe.common.ErrorCode;
import com.digitalwardrobe.common.UserContextHolder;
import com.digitalwardrobe.config.AppProperties;
import com.digitalwardrobe.config.JacksonConfig;
import com.digitalwardrobe.dto.UserDtos.CityVO;
import com.digitalwardrobe.dto.UserDtos.HomeVO;
import com.digitalwardrobe.dto.UserDtos.LoginVO;
import com.digitalwardrobe.dto.UserDtos.PreferenceRequest;
import com.digitalwardrobe.dto.UserDtos.PreferenceVO;
import com.digitalwardrobe.dto.UserDtos.ProfileRequest;
import com.digitalwardrobe.dto.UserDtos.ProfileVO;
import com.digitalwardrobe.dto.UserDtos.SessionVO;
import com.digitalwardrobe.entity.AuthProvider;
import com.digitalwardrobe.entity.City;
import com.digitalwardrobe.entity.Photo;
import com.digitalwardrobe.entity.Session;
import com.digitalwardrobe.entity.User;
import com.digitalwardrobe.entity.UserPreference;
import com.digitalwardrobe.entity.Wardrobe;
import com.digitalwardrobe.external.QWeatherClient;
import com.digitalwardrobe.external.WeChatClient;
import com.digitalwardrobe.mapper.AuthProviderMapper;
import com.digitalwardrobe.mapper.CityMapper;
import com.digitalwardrobe.mapper.PhotoMapper;
import com.digitalwardrobe.mapper.SessionMapper;
import com.digitalwardrobe.mapper.UserMapper;
import com.digitalwardrobe.mapper.UserPreferenceMapper;
import com.digitalwardrobe.mapper.WardrobeMapper;
import com.digitalwardrobe.service.UserService;
import com.digitalwardrobe.storage.LocalObjectStorage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 用户与基础子系统业务实现（对应详细设计 4.1 UserServiceImpl）。
 */
@Service
public class UserServiceImpl implements UserService {
    private static final Logger log = LoggerFactory.getLogger(UserServiceImpl.class);
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Set<String> OCCASIONS = Set.of("日常", "通勤", "运动", "正式");
    public static final String DEFAULT_OCCASION = "日常";
    public static final String DEFAULT_UNIT = "C";

    /** 城市字典初始项的近似坐标，仅在和风天气不可用/未配置时用于定位解析回退 */
    private static final Map<String, double[]> CITY_COORDS = Map.ofEntries(
            Map.entry("101010100", new double[]{39.90, 116.41}), Map.entry("101020100", new double[]{31.23, 121.47}),
            Map.entry("101280101", new double[]{23.13, 113.26}), Map.entry("101280601", new double[]{22.54, 114.06}),
            Map.entry("101210101", new double[]{30.27, 120.15}), Map.entry("101190101", new double[]{32.06, 118.80}),
            Map.entry("101270101", new double[]{30.57, 104.07}), Map.entry("101200101", new double[]{30.59, 114.31}),
            Map.entry("101110101", new double[]{34.34, 108.94}), Map.entry("101040100", new double[]{29.56, 106.55}),
            Map.entry("101030100", new double[]{39.13, 117.20}), Map.entry("101190401", new double[]{31.30, 120.58}),
            Map.entry("101250101", new double[]{28.23, 112.94}), Map.entry("101180101", new double[]{34.75, 113.63}),
            Map.entry("101120201", new double[]{36.07, 120.38}), Map.entry("101230201", new double[]{24.48, 118.09}));

    private final UserMapper userMapper;
    private final SessionMapper sessionMapper;
    private final UserPreferenceMapper preferenceMapper;
    private final AuthProviderMapper authProviderMapper;
    private final CityMapper cityMapper;
    private final PhotoMapper photoMapper;
    private final WardrobeMapper wardrobeMapper;
    private final WeChatClient weChatClient;
    private final QWeatherClient qWeatherClient;
    private final LocalObjectStorage storage;
    private final AppProperties props;

    public UserServiceImpl(UserMapper userMapper, SessionMapper sessionMapper, UserPreferenceMapper preferenceMapper,
                           AuthProviderMapper authProviderMapper, CityMapper cityMapper, PhotoMapper photoMapper,
                           WardrobeMapper wardrobeMapper, WeChatClient weChatClient, QWeatherClient qWeatherClient,
                           LocalObjectStorage storage, AppProperties props) {
        this.userMapper = userMapper;
        this.sessionMapper = sessionMapper;
        this.preferenceMapper = preferenceMapper;
        this.authProviderMapper = authProviderMapper;
        this.cityMapper = cityMapper;
        this.photoMapper = photoMapper;
        this.wardrobeMapper = wardrobeMapper;
        this.weChatClient = weChatClient;
        this.qWeatherClient = qWeatherClient;
        this.storage = storage;
        this.props = props;
    }

    private int uid() {
        return UserContextHolder.getUserId();
    }

    @Override
    @Transactional
    public LoginVO login(Integer providerId, String tempCredential) {
        int pid = providerId == null ? 1 : providerId;
        AuthProvider provider = authProviderMapper.selectById(pid);
        if (provider == null || !Boolean.TRUE.equals(provider.getEnabled())) {
            throw BizException.input("providerId", "暂不支持该登录方式");
        }
        if (pid != 1) {
            throw BizException.input("providerId", "暂不支持该登录方式");
        }
        WeChatClient.WeChatIdentity identity = weChatClient.exchangeCode(tempCredential);
        LocalDateTime now = LocalDateTime.now();
        User user = userMapper.selectOne(Wrappers.<User>lambdaQuery()
                .eq(User::getProviderId, pid).eq(User::getPlatformId, identity.platformId()));
        boolean firstLogin = false;
        if (user == null) {
            firstLogin = true;
            user = new User();
            user.setProviderId(pid);
            user.setPlatformId(identity.platformId());
            user.setNickname("衣橱用户" + (1000 + RANDOM.nextInt(9000)));
            user.setStatus(1);
            user.setCreatedAt(now);
            user.setUpdatedAt(now);
            userMapper.insert(user);
            ensurePreference(user.getUserId(), now);
            Wardrobe wardrobe = new Wardrobe();
            wardrobe.setOwnerId(user.getUserId());
            wardrobe.setInitialized(0);
            wardrobe.setGuideDismissed(0);
            wardrobe.setLastEntryCount(0);
            wardrobeMapper.insert(wardrobe);
            log.info("新用户首次登录 userId={} providerId={}", user.getUserId(), pid);
        } else if (user.getStatus() == null || user.getStatus() != 1) {
            throw new BizException(ErrorCode.SESSION_EXPIRED, "账号不可用，请联系管理员");
        }
        byte[] raw = new byte[32];
        RANDOM.nextBytes(raw);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
        Session session = new Session();
        session.setUserId(user.getUserId());
        session.setProviderId(pid);
        session.setTokenHash(LocalObjectStorage.sha256Hex(token));
        session.setStatus(1);
        session.setCreatedAt(now);
        session.setLastActiveAt(now);
        session.setExpireAt(now.plusHours(props.getSessionTtlHours()));
        sessionMapper.insert(session);
        return new LoginVO(user.getUserId(), true, session.getExpireAt().format(JacksonConfig.DATE_TIME), token, firstLogin);
    }

    @Override
    public boolean logout() {
        UserContextHolder.SessionUser ctx = UserContextHolder.get();
        if (ctx == null) {
            return true;
        }
        Session session = sessionMapper.selectById(ctx.sessionId());
        if (session != null && session.getStatus() != null && session.getStatus() == 1) {
            session.setStatus(3);
            session.setLastActiveAt(LocalDateTime.now());
            sessionMapper.updateById(session);
        }
        return true;
    }

    @Override
    public SessionVO getSession() {
        UserContextHolder.SessionUser ctx = UserContextHolder.get();
        if (ctx == null) {
            throw new BizException(ErrorCode.NOT_LOGIN, ErrorCode.NOT_LOGIN_MSG);
        }
        Session session = sessionMapper.selectById(ctx.sessionId());
        LocalDateTime now = LocalDateTime.now();
        if (session == null || session.getStatus() == null || session.getStatus() != 1
                || session.getExpireAt() == null || session.getExpireAt().isBefore(now)) {
            throw new BizException(ErrorCode.SESSION_EXPIRED, ErrorCode.SESSION_EXPIRED_MSG);
        }
        return new SessionVO(session.getUserId(), true, session.getExpireAt().format(JacksonConfig.DATE_TIME));
    }

    @Override
    public HomeVO getHomeSummary() {
        User user = requireUser();
        UserPreference pref = loadOrCreatePreference(uid());
        return new HomeVO(user.getNickname(), pref.getDefaultCityId(), pref.getDefaultOccasion(), pref.getSource());
    }

    @Override
    public ProfileVO getProfile() {
        User user = requireUser();
        return toProfileVO(user);
    }

    @Override
    @Transactional
    public ProfileVO updateProfile(ProfileRequest request) {
        if (request == null) {
            throw BizException.input("body", "请求内容不能为空");
        }
        User user = requireUser();
        boolean changed = false;
        if (request.isNicknamePresent()) {
            String nickname = request.getNickname() == null ? "" : request.getNickname().trim();
            if (nickname.isEmpty()) {
                throw new BizException(ErrorCode.INPUT_INVALID, "昵称不能为空", ErrorCode.field("nickname"));
            }
            if (nickname.length() > 32) {
                throw new BizException(ErrorCode.INPUT_INVALID, "昵称不能超过32个字符", ErrorCode.field("nickname"));
            }
            if (!nickname.equals(user.getNickname())) {
                user.setNickname(nickname);
                changed = true;
            }
        }
        Integer oldAvatar = user.getAvatarPhotoId();
        if (request.isAvatarPhotoIdPresent()) {
            Integer newAvatarId = request.getAvatarPhotoId();
            if (newAvatarId == null) {
                if (oldAvatar != null) {
                    user.setAvatarPhotoId(null);
                    changed = true;
                }
            } else {
                Photo photo = photoMapper.selectById(newAvatarId);
                if (photo == null || !photo.getOwnerId().equals(user.getUserId())) {
                    throw BizException.forbidden();
                }
                if (photo.getPurpose() == null || photo.getPurpose() != 2) {
                    throw BizException.input("avatarPhotoId", "头像照片用途不正确，请重新上传");
                }
                if (photo.getStatus() != null && photo.getStatus() == 3) {
                    throw BizException.input("avatarPhotoId", "头像照片已失效，请重新上传");
                }
                if (!newAvatarId.equals(oldAvatar)) {
                    user.setAvatarPhotoId(newAvatarId);
                    changed = true;
                }
                if (photo.getStatus() == null || photo.getStatus() != 2) {
                    photo.setStatus(2);
                    photoMapper.updateById(photo);
                }
            }
        }
        if (changed) {
            LocalDateTime now = LocalDateTime.now();
            user.setUpdatedAt(now);
            userMapper.updateById(user);
            // 旧头像不再被引用时置为待清理
            if (oldAvatar != null && !oldAvatar.equals(user.getAvatarPhotoId())) {
                Photo old = photoMapper.selectById(oldAvatar);
                if (old != null && isAvatarUnreferenced(old)) {
                    old.setStatus(3);
                    photoMapper.updateById(old);
                }
            }
        }
        return toProfileVO(user);
    }

    private boolean isAvatarUnreferenced(Photo photo) {
        Long avatarRefs = userMapper.selectCount(Wrappers.<User>lambdaQuery().eq(User::getAvatarPhotoId, photo.getPhotoId()));
        if (avatarRefs != null && avatarRefs > 0) {
            return false;
        }
        return photo.getItemId() == null;
    }

    private ProfileVO toProfileVO(User user) {
        String avatarUrl = null;
        if (user.getAvatarPhotoId() != null) {
            Photo photo = photoMapper.selectById(user.getAvatarPhotoId());
            if (photo != null) {
                avatarUrl = storage.signedUrl(photo.getOriginalKey(), props.getAccessUrlTtlSeconds());
            }
        }
        return new ProfileVO(user.getNickname(), user.getAvatarPhotoId(), avatarUrl);
    }

    @Override
    public PreferenceVO getPreference() {
        UserPreference pref = loadOrCreatePreference(uid());
        return toPreferenceVO(pref);
    }

    @Override
    public PreferenceVO updatePreference(PreferenceRequest request) {
        if (request == null) {
            throw BizException.input("body", "请求内容不能为空");
        }
        UserPreference pref = loadOrCreatePreference(uid());
        boolean changed = false;
        if (request.isDefaultCityIdPresent()) {
            String cityId = request.getDefaultCityId();
            if (cityId == null || cityId.isBlank()) {
                cityId = null;
            } else {
                cityId = cityId.trim();
                City city = cityMapper.selectById(cityId);
                if (city == null) {
                    throw new BizException(ErrorCode.INPUT_INVALID, "所选城市不存在，请重新选择", ErrorCode.field("defaultCityId"));
                }
            }
            if (!java.util.Objects.equals(cityId, pref.getDefaultCityId())) {
                pref.setDefaultCityId(cityId);
                changed = true;
            }
        }
        if (request.isDefaultOccasionPresent()) {
            String occasion = request.getDefaultOccasion();
            if (occasion != null) {
                occasion = occasion.trim();
                if (occasion.isEmpty()) {
                    occasion = null;
                } else if (!OCCASIONS.contains(occasion)) {
                    throw new BizException(ErrorCode.INPUT_INVALID, "常用场合取值不合法", ErrorCode.field("defaultOccasion"));
                }
            }
            if (!java.util.Objects.equals(occasion, pref.getDefaultOccasion())) {
                pref.setDefaultOccasion(occasion);
                changed = true;
            }
        }
        if (request.isTemperatureUnitPresent()) {
            String unit = request.getTemperatureUnit();
            if (unit == null || !("C".equals(unit) || "F".equals(unit))) {
                throw new BizException(ErrorCode.INPUT_INVALID, "温度单位只能为 C 或 F", ErrorCode.field("temperatureUnit"));
            }
            if (!unit.equals(pref.getTemperatureUnit())) {
                pref.setTemperatureUnit(unit);
                changed = true;
            }
        }
        if (changed) {
            pref.setSource("user");
            pref.setUpdatedAt(LocalDateTime.now());
            persistPreference(pref);
        }
        return toPreferenceVO(pref);
    }

    /**
     * 显式更新可空字段：MyBatis-Plus updateById 默认忽略 null 字段，
     * 直接传实体会导致 defaultCityId/defaultOccasion 无法清空。
     */
    private void persistPreference(UserPreference pref) {
        preferenceMapper.update(null, Wrappers.<UserPreference>lambdaUpdate()
                .eq(UserPreference::getPreferenceId, pref.getPreferenceId())
                .set(UserPreference::getDefaultCityId, pref.getDefaultCityId())
                .set(UserPreference::getDefaultOccasion, pref.getDefaultOccasion())
                .set(UserPreference::getTemperatureUnit, pref.getTemperatureUnit())
                .set(UserPreference::getSource, pref.getSource())
                .set(UserPreference::getUpdatedAt, pref.getUpdatedAt()));
    }

    @Override
    public PreferenceVO resetPreference(Boolean confirmed) {
        if (!Boolean.TRUE.equals(confirmed)) {
            throw new BizException(ErrorCode.INPUT_INVALID, "请确认恢复默认设置", ErrorCode.field("confirmed"));
        }
        UserPreference pref = loadOrCreatePreference(uid());
        pref.setDefaultCityId(null);
        pref.setDefaultOccasion(DEFAULT_OCCASION);
        pref.setTemperatureUnit(DEFAULT_UNIT);
        pref.setSource("default");
        pref.setUpdatedAt(LocalDateTime.now());
        persistPreference(pref);
        return toPreferenceVO(pref);
    }

    @Override
    public List<CityVO> searchCity(String keyword) {
        if (keyword == null || keyword.isBlank()) {
            return List.of();
        }
        String kw = keyword.trim();
        List<City> cities = cityMapper.selectList(Wrappers.<City>lambdaQuery()
                .and(w -> w.like(City::getName, kw).or().like(City::getAdm1, kw))
                .orderByAsc(City::getCityId).last("LIMIT 20"));
        if (cities.isEmpty()) {
            // 本地字典未命中时，尝试和风天气城市检索并回填字典
            for (QWeatherClient.CityInfo info : qWeatherClient.lookupCity(kw)) {
                City city = upsertCity(info);
                if (city != null) {
                    cities.add(city);
                }
                if (cities.size() >= 20) {
                    break;
                }
            }
        }
        List<CityVO> result = new ArrayList<>();
        for (City c : cities) {
            result.add(new CityVO(c.getCityId(), c.getName(), c.getAdm1(), c.getCountry()));
        }
        return result;
    }

    @Override
    public CityVO resolveCity(Double latitude, Double longitude) {
        if (latitude == null || longitude == null || latitude < -90 || latitude > 90 || longitude < -180 || longitude > 180) {
            throw new BizException(ErrorCode.INPUT_INVALID, "定位坐标不合法", ErrorCode.field("latitude"));
        }
        List<QWeatherClient.CityInfo> found = qWeatherClient.lookupCity(longitude + "," + latitude);
        if (!found.isEmpty()) {
            City city = upsertCity(found.get(0));
            if (city != null) {
                return new CityVO(city.getCityId(), city.getName(), city.getAdm1(), city.getCountry());
            }
        }
        // 天气服务不可用或未配置时的回退：取城市字典中坐标最近的城市
        List<City> all = cityMapper.selectList(null);
        City nearest = null;
        double best = Double.MAX_VALUE;
        for (City c : all) {
            double[] coord = CITY_COORDS.get(c.getCityId());
            if (coord == null) {
                continue;
            }
            double d = haversine(latitude, longitude, coord[0], coord[1]);
            if (d < best) {
                best = d;
                nearest = c;
            }
        }
        if (nearest == null) {
            throw new BizException(ErrorCode.EXTERNAL_ERROR, "定位解析失败，请手动选择城市", Map.of("field", "city"));
        }
        log.warn("坐标解析回退到最近城市字典项 cityId={} 距离={}km", nearest.getCityId(), Math.round(best));
        return new CityVO(nearest.getCityId(), nearest.getName(), nearest.getAdm1(), nearest.getCountry());
    }

    private static double haversine(double lat1, double lon1, double lat2, double lon2) {
        double r = 6371.0;
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        return 2 * r * Math.asin(Math.min(1.0, Math.sqrt(a)));
    }

    private City upsertCity(QWeatherClient.CityInfo info) {
        if (info == null || info.cityId() == null || info.name() == null) {
            return null;
        }
        City city = cityMapper.selectById(info.cityId());
        LocalDateTime now = LocalDateTime.now();
        if (city == null) {
            city = new City();
            city.setCityId(info.cityId());
            city.setName(info.name());
            city.setAdm1(info.adm1() == null ? "" : info.adm1());
            city.setCountry(info.country() == null ? "中国" : info.country());
            city.setUpdatedAt(now);
            cityMapper.insert(city);
        }
        return city;
    }

    private PreferenceVO toPreferenceVO(UserPreference pref) {
        String cityName = null;
        if (pref.getDefaultCityId() != null) {
            City city = cityMapper.selectById(pref.getDefaultCityId());
            if (city != null) {
                cityName = city.getName();
            }
        }
        return new PreferenceVO(pref.getDefaultCityId(), pref.getDefaultOccasion(), pref.getTemperatureUnit(), cityName,
                pref.getSource());
    }

    private UserPreference loadOrCreatePreference(int userId) {
        UserPreference pref = preferenceMapper.selectOne(Wrappers.<UserPreference>lambdaQuery()
                .eq(UserPreference::getUserId, userId));
        return pref != null ? pref : ensurePreference(userId, LocalDateTime.now());
    }

    private UserPreference ensurePreference(int userId, LocalDateTime now) {
        UserPreference existing = preferenceMapper.selectOne(Wrappers.<UserPreference>lambdaQuery()
                .eq(UserPreference::getUserId, userId));
        if (existing != null) {
            return existing;
        }
        UserPreference pref = new UserPreference();
        pref.setUserId(userId);
        pref.setDefaultCityId(null);
        pref.setDefaultOccasion(DEFAULT_OCCASION);
        pref.setTemperatureUnit(DEFAULT_UNIT);
        pref.setSource("default");
        pref.setUpdatedAt(now);
        preferenceMapper.insert(pref);
        return pref;
    }

    private User requireUser() {
        User user = userMapper.selectById(uid());
        if (user == null) {
            throw new BizException(ErrorCode.NOT_LOGIN, ErrorCode.NOT_LOGIN_MSG);
        }
        return user;
    }
}
