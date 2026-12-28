package com.digitalwardrobe.external;

import com.digitalwardrobe.common.BizException;
import com.digitalwardrobe.common.ErrorCode;
import com.digitalwardrobe.common.JsonUtil;
import com.digitalwardrobe.config.AppProperties;
import com.fasterxml.jackson.core.type.TypeReference;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.zip.GZIPInputStream;

/**
 * 和风天气真实接入（《概要设计规约》2.5.1）：EdDSA（Ed25519）JWT 认证；
 * 先按城市字典编号解析经纬度，再并行查询每日预报与实时天气；单次调用限 3 秒，
 * 仅遇瞬时故障且剩余时间足够时重试至多一次，鉴权/参数/限流错误不重试。
 */
@Component
public class QWeatherApiClient implements QWeatherClient {
    private static final Logger log = LoggerFactory.getLogger(QWeatherApiClient.class);
    private static final ZoneId CN = ZoneId.of("Asia/Shanghai");
    private static final long CALL_TIMEOUT_MS = 3000;

    private final AppProperties props;
    private final RestClient restClient;
    private final ExecutorService weatherExecutor;
    private volatile PrivateKey privateKey;

    public QWeatherApiClient(AppProperties props) {
        this.props = props;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(3));
        factory.setReadTimeout(Duration.ofSeconds(3));
        this.restClient = RestClient.builder().requestFactory(factory).build();
        this.weatherExecutor = Executors.newFixedThreadPool(4, r -> {
            Thread t = new Thread(r, "qweather-call");
            t.setDaemon(true);
            return t;
        });
    }

    @PreDestroy
    public void shutdown() {
        weatherExecutor.shutdownNow();
    }

    private boolean configured() {
        AppProperties.Qweather q = props.getQweather();
        return notBlank(q.getApiHost()) && notBlank(q.getKeyId()) && notBlank(q.getDevId()) && notBlank(q.getProjectId());
    }

    private static boolean notBlank(String s) {
        return s != null && !s.isBlank();
    }

    private String baseUrl() {
        String host = props.getQweather().getApiHost().trim();
        if (!host.startsWith("http://") && !host.startsWith("https://")) {
            host = "https://" + host;
        }
        return host.endsWith("/") ? host.substring(0, host.length() - 1) : host;
    }

    private synchronized PrivateKey privateKey() {
        if (privateKey != null) {
            return privateKey;
        }
        try {
            Path path = Path.of(props.getQweather().getPrivateKeyPath());
            if (!Files.exists(path)) {
                throw new IllegalStateException("和风天气私钥文件不存在: " + path.toAbsolutePath());
            }
            String pem = Files.readString(path, StandardCharsets.UTF_8);
            String base64 = pem.replaceAll("-----BEGIN [A-Z ]+-----", "")
                    .replaceAll("-----END [A-Z ]+-----", "")
                    .replaceAll("\\s", "");
            byte[] der = Base64.getDecoder().decode(base64);
            privateKey = KeyFactory.getInstance("Ed25519").generatePrivate(new PKCS8EncodedKeySpec(der));
            return privateKey;
        } catch (Exception e) {
            log.error("加载和风天气 Ed25519 私钥失败: {}", e.getMessage());
            throw unavailable(false);
        }
    }

    private String buildJwt() {
        AppProperties.Qweather q = props.getQweather();
        try {
            long now = Instant.now().getEpochSecond();
            String header = b64Url(("{\"alg\":\"EdDSA\",\"kid\":\"" + q.getKeyId() + "\"}").getBytes(StandardCharsets.UTF_8));
            String payload = b64Url(("{\"iss\":\"" + q.getDevId() + "\",\"sub\":\"" + q.getProjectId()
                    + "\",\"iat\":" + (now - 30) + ",\"exp\":" + (now + 900) + "}").getBytes(StandardCharsets.UTF_8));
            String signingInput = header + "." + payload;
            Signature signature = Signature.getInstance("Ed25519");
            signature.initSign(privateKey());
            signature.update(signingInput.getBytes(StandardCharsets.UTF_8));
            return signingInput + "." + b64Url(signature.sign());
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            log.error("生成和风天气 JWT 失败", e);
            throw unavailable(false);
        }
    }

    private static String b64Url(byte[] bytes) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static BizException unavailable(boolean retryable) {
        return new BizException(ErrorCode.WEATHER_UNAVAILABLE, ErrorCode.WEATHER_UNAVAILABLE_MSG,
                Map.of("retryable", retryable));
    }

    /**
     * 带 JWT 的 GET 请求：单次 3 秒超时；仅超时/网络/5xx 等瞬时故障重试一次，
     * 鉴权、参数、限流（4xx）错误不重试。
     */
    private String getWithRetry(String pathAndQuery) {
        String jwt = buildJwt();
        URI uri = URI.create(baseUrl() + pathAndQuery);
        long start = System.nanoTime();
        for (int attempt = 0; attempt < 2; attempt++) {
            try {
                ResponseEntity<byte[]> resp = restClient.get().uri(uri)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + jwt)
                        .header(HttpHeaders.ACCEPT_ENCODING, "gzip")
                        .retrieve()
                        .toEntity(byte[].class);
                byte[] raw = resp.getBody();
                if (raw == null) {
                    throw unavailable(true);
                }
                String contentEncoding = resp.getHeaders().getFirst(HttpHeaders.CONTENT_ENCODING);
                if (contentEncoding != null && contentEncoding.toLowerCase().contains("gzip")) {
                    try (GZIPInputStream gis = new GZIPInputStream(new ByteArrayInputStream(raw))) {
                        raw = gis.readAllBytes();
                    }
                }
                return new String(raw, StandardCharsets.UTF_8);
            } catch (HttpClientErrorException e) {
                log.warn("和风天气请求被拒绝 status={} body={}", e.getStatusCode().value(), e.getResponseBodyAsString());
                throw unavailable(false);
            } catch (HttpServerErrorException | ResourceAccessException e) {
                long elapsedMs = (System.nanoTime() - start) / 1_000_000;
                if (attempt == 0 && elapsedMs + 300 < CALL_TIMEOUT_MS) {
                    log.warn("和风天气请求瞬时失败，准备重试（已耗时 {}ms）: {}", elapsedMs, e.getMessage());
                    continue;
                }
                log.warn("和风天气请求失败: {}", e.getMessage());
                throw unavailable(true);
            } catch (Exception e) {
                long elapsedMs = (System.nanoTime() - start) / 1_000_000;
                if (attempt == 0 && elapsedMs + 300 < CALL_TIMEOUT_MS) {
                    log.warn("和风天气请求异常，准备重试（已耗时 {}ms）: {}", elapsedMs, e.getMessage());
                    continue;
                }
                log.warn("和风天气请求异常: {}", e.getMessage());
                throw unavailable(true);
            }
        }
        throw unavailable(true);
    }

    @Override
    public DailyWeather fetchDaily(String cityId, String cityName) {
        if (props.isDevStub()) {
            return stubDaily(cityId, cityName);
        }
        if (!configured()) {
            log.error("和风天气未配置（QWEATHER_API_HOST/KEY_ID/DEV_ID/PROJECT_ID）");
            throw unavailable(false);
        }
        if (cityId == null || cityId.isBlank()) {
            throw unavailable(false);
        }
        // 1. 按城市字典编号解析经纬度，并核对返回的地点标识
        GeoPoint point = resolveCoordinates(cityId.trim());
        String lat = enc(point.lat());
        String lon = enc(point.lon());

        // 2. 按纬度、经度并行查询每日预报和实时天气
        CompletableFuture<String> dailyFuture = CompletableFuture.supplyAsync(
                () -> getWithRetry("/weather/v1/daily/" + lat + "/" + lon + "?days=1&localTime=true&lang=zh"),
                weatherExecutor);
        CompletableFuture<String> currentFuture = CompletableFuture.supplyAsync(
                () -> getWithRetry("/weather/v1/current/" + lat + "/" + lon + "?localTime=true&lang=zh"),
                weatherExecutor);
        String dailyBody;
        String currentBody;
        try {
            dailyBody = dailyFuture.get(CALL_TIMEOUT_MS * 2L + 500, TimeUnit.MILLISECONDS);
            currentBody = currentFuture.get(CALL_TIMEOUT_MS * 2L + 500, TimeUnit.MILLISECONDS);
        } catch (ExecutionException e) {
            dailyFuture.cancel(true);
            currentFuture.cancel(true);
            if (e.getCause() instanceof BizException be) {
                throw be;
            }
            log.warn("和风天气并行查询失败: {}", e.getCause() == null ? e.getMessage() : e.getCause().getMessage());
            throw unavailable(true);
        } catch (Exception e) {
            dailyFuture.cancel(true);
            currentFuture.cancel(true);
            log.warn("和风天气并行查询超时: {}", e.getMessage());
            throw unavailable(true);
        }

        log.debug("和风天气响应 daily={} current={}", dailyBody, currentBody);
        // 3. 解析每日预报：取覆盖当地当天的记录，读取最低气温与单位
        Map<String, Object> dailyJson = parse(dailyBody);
        checkCode(dailyJson);
        LocalDate today = LocalDate.now(CN);
        Map<String, Object> d0 = pickForecastCovering(dailyJson.get("days"), today);
        if (d0 == null) {
            log.warn("和风天气预报未覆盖当天 cityId={} today={}", cityId, today);
            throw unavailable(true);
        }
        LocalDate weatherDate = today;
        String forecastStart = str(d0.get("forecastStartTime"));
        if (forecastStart != null && !forecastStart.isBlank()) {
            LocalDate parsed = parseOffsetDate(forecastStart);
            if (parsed == null) {
                log.warn("和风天气预报时间格式无法解析: {}", forecastStart);
                throw unavailable(true);
            }
            weatherDate = parsed;
        }
        BigDecimal tempMin = temperatureCelsius(d0.get("temperatureMin"));
        if (tempMin == null) {
            log.warn("和风天气预报缺少最低气温或单位: {}", d0.get("temperatureMin"));
            throw unavailable(true);
        }

        // 4. 解析实时天气：condition.text → 天气现象，validTime → 数据时间
        Map<String, Object> currentJson = parse(currentBody);
        checkCode(currentJson);
        String validTime = str(currentJson.get("validTime"));
        String conditionText = null;
        if (currentJson.get("condition") instanceof Map<?, ?> cond) {
            conditionText = str(cond.get("text"));
        }
        if (validTime == null || validTime.isBlank() || conditionText == null || conditionText.isBlank()) {
            log.warn("和风天气实况缺少天气现象或时间 validTime={} condition={}", validTime, currentJson.get("condition"));
            throw unavailable(true);
        }
        LocalDateTime dataAt = parseOffsetTime(validTime);
        if (dataAt == null) {
            log.warn("和风天气实况时间格式无法解析: {}", validTime);
            throw unavailable(true);
        }
        String phenomenon = conditionText.trim();
        if (phenomenon.length() > 32) {
            phenomenon = phenomenon.substring(0, 32);
        }
        List<String> attributions = new ArrayList<>();
        collectAttributions(dailyJson, attributions);
        if (attributions.isEmpty()) {
            collectAttributions(currentJson, attributions);
        }
        return new DailyWeather(cityId, weatherDate, tempMin.setScale(4, RoundingMode.HALF_UP), phenomenon, dataAt, attributions);
    }

    private record GeoPoint(String lat, String lon) {
    }

    /**
     * 调用 /geo/v2/city/lookup 按城市编号解析经纬度，并核对返回的地点标识。
     */
    private GeoPoint resolveCoordinates(String cityId) {
        String body;
        try {
            body = getWithRetry("/geo/v2/city/lookup?location=" + enc(cityId) + "&lang=zh");
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            log.warn("和风天气城市坐标解析失败 cityId={}: {}", cityId, e.getMessage());
            throw unavailable(true);
        }
        Map<String, Object> json = parse(body);
        checkCode(json);
        for (Map<String, Object> loc : listOfMaps(json.get("location"))) {
            String id = str(loc.get("id"));
            if (id != null && id.equals(cityId)) {
                String lat = str(loc.get("lat"));
                String lon = str(loc.get("lon"));
                if (lat == null || lat.isBlank() || lon == null || lon.isBlank()) {
                    log.warn("和风天气城市坐标缺失 cityId={}", cityId);
                    throw unavailable(true);
                }
                return new GeoPoint(lat.trim(), lon.trim());
            }
        }
        log.warn("和风天气城市坐标未匹配 cityId={}", cityId);
        throw unavailable(false);
    }

    @Override
    public List<CityInfo> lookupCity(String location) {
        if (props.isDevStub() || !configured() || location == null || location.isBlank()) {
            return List.of();
        }
        try {
            String body = getWithRetry("/geo/v2/city/lookup?location=" + enc(location) + "&lang=zh");
            Map<String, Object> json = parse(body);
            checkCode(json);
            List<CityInfo> result = new ArrayList<>();
            for (Map<String, Object> loc : listOfMaps(json.get("location"))) {
                String id = str(loc.get("id"));
                String name = str(loc.get("name"));
                if (id == null || name == null) {
                    continue;
                }
                result.add(new CityInfo(id, name, str(loc.get("adm1")), str(loc.get("country"))));
            }
            return result;
        } catch (Exception e) {
            log.warn("和风天气城市检索失败: {}", e.getMessage());
            return List.of();
        }
    }

    private static void checkCode(Map<String, Object> json) {
        String code = str(json.get("code"));
        if (code != null && !"200".equals(code)) {
            log.warn("和风天气返回错误 code={}", code);
            throw unavailable("429".equals(code) || "500".equals(code));
        }
    }

    /**
     * 取预报区间覆盖当地当天的记录；forecastStartTime 为时段起点，forecastEndTime 为时段终点（不含）。
     */
    private static Map<String, Object> pickForecastCovering(Object daysObj, LocalDate today) {
        List<Map<String, Object>> days = listOfMaps(daysObj);
        Map<String, Object> fallback = null;
        for (Map<String, Object> d : days) {
            LocalDate start = parseOffsetDate(str(d.get("forecastStartTime")));
            LocalDate end = parseOffsetDate(str(d.get("forecastEndTime")));
            if (start == null) {
                continue;
            }
            if (fallback == null) {
                fallback = d;
            }
            boolean covers = !today.isBefore(start) && (end == null ? today.equals(start) : today.isBefore(end));
            if (covers) {
                return d;
            }
        }
        // 仅返回单日记录且未带 forecastStartTime 时无法判断，返回空；否则返回首条兜底
        return days.size() == 1 && parseOffsetDate(str(days.get(0).get("forecastStartTime"))) == null ? null : fallback;
    }

    /**
     * 读取 temperatureMin.value 并按摄氏度返回；单位缺失或无法识别时返回 null。
     */
    private static BigDecimal temperatureCelsius(Object tempMinObj) {
        if (!(tempMinObj instanceof Map<?, ?> m)) {
            return null;
        }
        Object valueObj = m.get("value");
        Object unitObj = m.get("unit");
        if (valueObj == null || unitObj == null) {
            return null;
        }
        BigDecimal value;
        try {
            value = new BigDecimal(String.valueOf(valueObj).trim());
        } catch (Exception e) {
            return null;
        }
        String unit = String.valueOf(unitObj).trim();
        if (unit.contains("F") || unit.contains("℉")) {
            return value.subtract(BigDecimal.valueOf(32)).multiply(BigDecimal.valueOf(5))
                    .divide(BigDecimal.valueOf(9), 4, RoundingMode.HALF_UP);
        }
        if (unit.contains("C") || unit.contains("℃")) {
            return value;
        }
        return null;
    }

    private static void collectAttributions(Map<String, Object> json, List<String> out) {
        if (json == null) {
            return;
        }
        // 新版响应：metadata.attributions 字符串数组
        if (json.get("metadata") instanceof Map<?, ?> meta && meta.get("attributions") instanceof List<?> al) {
            for (Object a : al) {
                if (a != null) {
                    out.add(String.valueOf(a));
                }
            }
        }
        // 兼容旧版响应：refer.sources
        if (out.isEmpty() && json.get("refer") instanceof Map<?, ?> refer && refer.get("sources") instanceof List<?> sl) {
            for (Object s : sl) {
                if (s != null) {
                    out.add(String.valueOf(s));
                }
            }
        }
    }

    private DailyWeather stubDaily(String cityId, String cityName) {
        int h = Math.abs((cityId == null ? "0" : cityId).hashCode());
        String[] phenomena = {"晴", "多云", "阴", "小雨", "晴"};
        BigDecimal[] temps = {BigDecimal.valueOf(22), BigDecimal.valueOf(18.5), BigDecimal.valueOf(15), BigDecimal.valueOf(12), BigDecimal.valueOf(26)};
        int i = h % phenomena.length;
        log.info("[dev-stub] 和风天气 city={} -> {} {}℃", cityId, phenomena[i], temps[i]);
        return new DailyWeather(cityId, LocalDate.now(CN), temps[i].setScale(4, RoundingMode.HALF_UP), phenomena[i],
                LocalDateTime.now(CN).withNano(0), List.of("QWeather"));
    }

    private static String enc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }

    private static Map<String, Object> parse(String body) {
        try {
            return JsonUtil.fromJson(body == null ? "{}" : body, new TypeReference<Map<String, Object>>() {
            });
        } catch (Exception e) {
            throw unavailable(true);
        }
    }

    private static List<Map<String, Object>> listOfMaps(Object o) {
        if (!(o instanceof List<?> list)) {
            return List.of();
        }
        List<Map<String, Object>> result = new ArrayList<>();
        for (Object item : list) {
            if (item instanceof Map<?, ?> m) {
                @SuppressWarnings("unchecked")
                Map<String, Object> cast = (Map<String, Object>) m;
                result.add(cast);
            }
        }
        return result;
    }

    private static String str(Object o) {
        return o == null ? null : String.valueOf(o);
    }

    private static LocalDate parseOffsetDate(String text) {
        LocalDateTime dt = parseOffsetTime(text);
        return dt == null ? null : dt.toLocalDate();
    }

    private static LocalDateTime parseOffsetTime(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        try {
            return OffsetDateTime.parse(text.trim()).atZoneSameInstant(CN).toLocalDateTime();
        } catch (Exception ignored) {
        }
        try {
            return LocalDateTime.parse(text.trim().replace(' ', 'T'));
        } catch (Exception ignored) {
        }
        return null;
    }
}
