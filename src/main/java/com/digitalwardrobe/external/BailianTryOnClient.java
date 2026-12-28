package com.digitalwardrobe.external;

import com.digitalwardrobe.common.ImageUtil;
import com.digitalwardrobe.common.JsonUtil;
import com.digitalwardrobe.config.AppProperties;
import com.fasterxml.jackson.core.type.TypeReference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * 阿里云百炼 AI 试衣接入（qwen-image-2.1-turbo，DashScope 多模态生成同步接口）：
 * POST {DASHSCOPE_BASE_URL}/api/v1/services/aigc/multimodal-generation/generation
 * 请求体：model + input.messages[0].content（衣物图在前、人物图在后、最后为试穿指令文本）
 *        + parameters {watermark:false, prompt_extend:true}；
 * 不使用 X-DashScope-Async，没有上游 task_id，也没有 /api/v1/tasks/{task_id} 查询接口。
 * 响应：output.choices[0].message.content[].image 为结果图临时地址（24 小时有效，须及时下载转存）。
 * <p>
 * 方案 A（内部异步任务契约，见 docs/外部服务接入说明.md 5.2）：
 * 本地任务号由 {@link #newTaskId(String)} 生成并写入 try_on_record.external_task_id；
 * {@link #generate(TryOnSubmit)} 在业务层后台线程中同步调用上游，底层最长等待 45 秒：
 * 业务层 25 秒未收到结果即把记录置为“状态待确认”，之后到达的结果按迟到响应只回填非终态记录。
 * 403 AllocationQuota.FreeTierOnly. 等额度错误映射为 QUOTA_EXHAUSTED 按失败降级，不重试、不自动重提。
 * <p>
 * 图片引用：公网地址直接传入；本地回环地址（本地对象存储）由服务端读取后转 Base64 data URL 传入
 * （STORAGE_PUBLIC_BASE_URL 为空时的回退方式；配置公网前缀后直接使用公网 URL）。
 * <p>
 * 开发联调（app.dev-stub=true）时不调用真实接口，按 requestId 前缀返回模拟结果：
 * stub-quota- 额度不足、stub-fail- 生成失败、stub-slow- 超过 25 秒后迟到成功、stub-slowfail- 超过 25 秒后迟到失败、
 * stub-invalid- 返回无法解析的结果图（结果拒绝）、stub-savefail- 结果转存前两次失败（待保存重试），
 * 其余立即成功（stub://placeholder/{requestId}）。
 */
@Component
public class BailianTryOnClient implements TryOnClient {
    private static final Logger log = LoggerFactory.getLogger(BailianTryOnClient.class);
    private static final long BASE64_SOFT_LIMIT = 6L * 1024 * 1024;
    private static final int CONNECT_TIMEOUT_SECONDS = 5;
    /** 底层同步请求最长等待：业务层 25 秒软超时后进入状态待确认，之后到达的结果作为迟到响应回填非终态记录。 */
    private static final int HARD_READ_TIMEOUT_SECONDS = 45;
    private static final String GENERATION_PATH = "/api/v1/services/aigc/multimodal-generation/generation";
    private static final long STUB_SLOW_DELAY_MS = 27_000L;

    private final AppProperties props;
    private final RestClient restClient;

    public BailianTryOnClient(AppProperties props) {
        this.props = props;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(CONNECT_TIMEOUT_SECONDS));
        factory.setReadTimeout(Duration.ofSeconds(HARD_READ_TIMEOUT_SECONDS));
        this.restClient = RestClient.builder().requestFactory(factory).build();
    }

    private String base() {
        String base = props.getDashscope().getBaseUrl();
        if (base == null || base.isBlank()) {
            base = "https://dashscope.aliyuncs.com";
        }
        return base.endsWith("/") ? base.substring(0, base.length() - 1) : base;
    }

    private String apiKey() {
        return props.getDashscope().getApiKey();
    }

    private String model() {
        String model = props.getDashscope().getTryonModel();
        return model == null ? "" : model.trim();
    }

    @Override
    public String newTaskId(String requestId) {
        // 适配层本地任务号：与 recordId 分开保存，写入 external_task_id（唯一索引，长度 ≤ 96）
        return "dw-" + UUID.randomUUID().toString().replace("-", "");
    }

    @Override
    public TryOnTaskState generate(TryOnSubmit submit) {
        if (props.isDevStub()) {
            return stubGenerate(submit);
        }
        String key = apiKey();
        if (key == null || key.isBlank()) {
            log.error("未配置 DASHSCOPE_API_KEY，试穿生成失败");
            return failed("TRYON_NOT_CONFIGURED");
        }
        String model = model();
        if (model.isBlank()) {
            log.error("未配置 BAILIAN_TRYON_MODEL，试穿生成失败");
            return failed("TRYON_NOT_CONFIGURED");
        }
        if (submit == null || submit.personImageUrl() == null || submit.personImageUrl().isBlank()) {
            return failed("TRYON_INPUT_MISSING");
        }
        List<Garment> garments = new ArrayList<>();
        if (submit.garments() != null) {
            for (Garment g : submit.garments()) {
                if (g != null && g.url() != null && !g.url().isBlank()) {
                    garments.add(g);
                }
            }
        }
        if (garments.isEmpty()) {
            return failed("TRYON_INPUT_MISSING");
        }

        // content 顺序按实测：衣物图在前、人物图在后、最后为试穿指令文本
        List<Object> content = new ArrayList<>();
        StringBuilder prompt = new StringBuilder();
        int imageIndex = 1;
        for (Garment g : garments) {
            String ref = imageRef(g.url());
            if (ref == null) {
                log.warn("试穿衣物图片读取失败 requestId={} itemId={}", submit.requestId(), g.itemId());
                return failed("TRYON_INPUT_MISSING");
            }
            content.add(Map.of("image", ref));
            prompt.append("图").append(imageIndex++).append("是")
                    .append(g.slot() == null || g.slot().isBlank() ? "衣物" : g.slot()).append("衣物；");
        }
        String personRef = imageRef(submit.personImageUrl());
        if (personRef == null) {
            log.warn("试穿人体照片读取失败 requestId={}", submit.requestId());
            return failed("TRYON_INPUT_MISSING");
        }
        content.add(Map.of("image", personRef));
        prompt.append("图").append(imageIndex).append("是人物全身照。")
                .append("请让人物换上上述参考图中的衣物，保持人物面部五官、发型、姿势、体型、肤色和背景环境不变，")
                .append("衣物的款式、颜色、图案和质感与参考图一致，生成真实自然的全身试穿效果照片；")
                .append("未提供参考图的部位保持人物原有穿着。");
        content.add(Map.of("text", prompt.toString()));

        Map<String, Object> message = new LinkedHashMap<>();
        message.put("role", "user");
        message.put("content", content);
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("messages", List.of(message));
        Map<String, Object> parameters = new LinkedHashMap<>();
        parameters.put("watermark", false);
        parameters.put("prompt_extend", true);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", model);
        body.put("input", input);
        body.put("parameters", parameters);

        long start = System.currentTimeMillis();
        try {
            String resp = restClient.post().uri(base() + GENERATION_PATH)
                    .header("Authorization", "Bearer " + key)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(JsonUtil.toJson(body))
                    .retrieve()
                    .body(String.class);
            long cost = System.currentTimeMillis() - start;
            Map<String, Object> json = parseQuietly(resp);
            String resultUrl = resultImageOf(json);
            if (resultUrl != null && !resultUrl.isBlank()) {
                log.info("试穿同步生成成功 requestId={} model={} 参考图数={} 耗时={}ms", submit.requestId(), model,
                        imageIndex, cost);
                return new TryOnTaskState("SUCCEEDED", resultUrl, null);
            }
            String code = text(json.get("code"));
            String msg = text(json.get("message"));
            String mapped = mapError(0, code, msg, resp);
            log.warn("试穿同步生成未返回结果图 requestId={} 耗时={}ms code={} mapped={} msg={}", submit.requestId(), cost,
                    code, mapped, msg);
            return failed(mapped);
        } catch (RestClientResponseException e) {
            long cost = System.currentTimeMillis() - start;
            int status = e.getStatusCode().value();
            String respBody = e.getResponseBodyAsString();
            Map<String, Object> errJson = parseQuietly(respBody);
            String code = text(errJson.get("code"));
            String msg = text(errJson.get("message"));
            String mapped = mapError(status, code, msg, respBody);
            if ("QUOTA_EXHAUSTED".equals(mapped)) {
                log.warn("试穿生成免费额度不足（status={} code={}），按失败降级且不重试 requestId={} 耗时={}ms", status, code,
                        submit.requestId(), cost);
            } else {
                log.warn("试穿同步生成失败 requestId={} status={} code={} mapped={} 耗时={}ms msg={}", submit.requestId(),
                        status, code, mapped, cost, msg);
            }
            return failed(mapped);
        } catch (Exception e) {
            long cost = System.currentTimeMillis() - start;
            String mapped;
            if (isTimeout(e)) {
                mapped = "TRYON_TIMEOUT";
                log.warn("试穿同步生成超时 requestId={} 耗时={}ms: {}", submit.requestId(), cost, e.getMessage());
            } else if (isNetwork(e)) {
                mapped = "TRYON_NETWORK_ERROR";
                log.warn("试穿同步生成网络异常 requestId={} 耗时={}ms: {}", submit.requestId(), cost, e.getMessage());
            } else {
                mapped = "TRYON_FAILED";
                log.warn("试穿同步生成异常 requestId={} 耗时={}ms: {}", submit.requestId(), cost, e.getMessage());
            }
            return failed(mapped);
        }
    }

    private TryOnTaskState stubGenerate(TryOnSubmit submit) {
        String rid = submit == null || submit.requestId() == null ? "" : submit.requestId();
        if (rid.startsWith("stub-quota-")) {
            log.info("[dev-stub] 模拟试穿额度不足 requestId={}", rid);
            return failed("QUOTA_EXHAUSTED");
        }
        if (rid.startsWith("stub-fail-")) {
            log.info("[dev-stub] 模拟试穿生成失败 requestId={}", rid);
            return failed("TRYON_FAILED");
        }
        if (rid.startsWith("stub-slowfail-")) {
            if (!sleepQuietly(STUB_SLOW_DELAY_MS)) {
                return failed("TRYON_FAILED");
            }
            log.info("[dev-stub] 模拟试穿迟到失败 requestId={}", rid);
            return failed("TRYON_FAILED");
        }
        if (rid.startsWith("stub-invalid-")) {
            log.info("[dev-stub] 模拟试穿返回无效结果图 requestId={}", rid);
            return new TryOnTaskState("SUCCEEDED", "stub://invalid/" + rid, null);
        }
        if (rid.startsWith("stub-savefail-")) {
            log.info("[dev-stub] 模拟试穿结果转存前两次失败 requestId={}", rid);
            return new TryOnTaskState("SUCCEEDED", "stub://flaky/" + rid, null);
        }
        if (rid.startsWith("stub-slow-")) {
            if (!sleepQuietly(STUB_SLOW_DELAY_MS)) {
                return failed("TRYON_FAILED");
            }
            log.info("[dev-stub] 模拟试穿迟到成功 requestId={}", rid);
            return new TryOnTaskState("SUCCEEDED", "stub://placeholder/" + rid, null);
        }
        log.info("[dev-stub] 试穿同步生成成功 requestId={}", rid);
        return new TryOnTaskState("SUCCEEDED", "stub://placeholder/" + rid, null);
    }

    private static boolean sleepQuietly(long ms) {
        try {
            Thread.sleep(ms);
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    /**
     * 把图片地址转为同步接口可接受的引用：
     * 公网地址直接使用；本地回环地址（本地对象存储）读取字节后转为 Base64 data URL。
     */
    private static String imageRef(String url) {
        if (url == null || url.isBlank()) {
            return null;
        }
        String lower = url.toLowerCase(Locale.ROOT);
        boolean local = lower.contains("://127.0.0.1") || lower.contains("://localhost") || lower.contains("://[::1]");
        if (!local) {
            return url;
        }
        try {
            HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
            HttpRequest req = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(15)).GET().build();
            HttpResponse<byte[]> resp = client.send(req, HttpResponse.BodyHandlers.ofByteArray());
            if (resp.statusCode() != 200) {
                log.warn("读取本地图片失败 status={} url={}", resp.statusCode(), stripQuery(url));
                return null;
            }
            byte[] bytes = resp.body();
            String ext = "jpg";
            if (bytes.length >= 4 && (bytes[0] & 0xFF) == 0x89 && bytes[1] == 'P' && bytes[2] == 'N' && bytes[3] == 'G') {
                ext = "png";
            }
            if (bytes.length > BASE64_SOFT_LIMIT) {
                bytes = ImageUtil.thumbnail(bytes, ext, 1600);
            }
            String mime = "png".equals(ext) ? "image/png" : "image/jpeg";
            return "data:" + mime + ";base64," + Base64.getEncoder().encodeToString(bytes);
        } catch (Exception e) {
            log.warn("读取本地图片异常 url={}: {}", stripQuery(url), e.getMessage());
            return null;
        }
    }

    /** 日志中只保留地址路径，避免输出签名参数。 */
    private static String stripQuery(String url) {
        if (url == null) {
            return "";
        }
        int q = url.indexOf('?');
        return q < 0 ? url : url.substring(0, q);
    }

    /** 从同步响应中取结果图地址：output.choices[0].message.content[].image。 */
    private static String resultImageOf(Map<String, Object> json) {
        if (json == null) {
            return null;
        }
        Object outputObj = json.get("output");
        if (!(outputObj instanceof Map<?, ?> output)) {
            return null;
        }
        Object choices = output.get("choices");
        if (!(choices instanceof List<?> list)) {
            return null;
        }
        for (Object c : list) {
            if (!(c instanceof Map<?, ?> cm)) {
                continue;
            }
            Object msg = cm.get("message");
            if (!(msg instanceof Map<?, ?> mm)) {
                continue;
            }
            Object content = mm.get("content");
            if (!(content instanceof List<?> parts)) {
                continue;
            }
            for (Object p : parts) {
                if (p instanceof Map<?, ?> pm && pm.get("image") != null
                        && !String.valueOf(pm.get("image")).isBlank()) {
                    return String.valueOf(pm.get("image"));
                }
            }
        }
        return null;
    }

    /**
     * 错误映射：额度不足（403 AllocationQuota.FreeTierOnly.）→ QUOTA_EXHAUSTED；限流 → TRYON_RATE_LIMITED；
     * 鉴权失败 → TRYON_AUTH_FAILED；服务端错误 → TRYON_UPSTREAM_ERROR；其余 4xx → TRYON_BAD_REQUEST；
     * 未知错误统一归为通用生成失败代码 TRYON_FAILED。
     */
    static String mapError(int status, String code, String msg, String body) {
        String c = code == null ? "" : code;
        String m = msg == null ? "" : msg;
        String b = body == null ? "" : body;
        String lowerMsg = m.toLowerCase(Locale.ROOT);
        if (c.contains("AllocationQuota") || m.contains("AllocationQuota") || b.contains("AllocationQuota.FreeTierOnly")) {
            return "QUOTA_EXHAUSTED";
        }
        if (c.contains("Throttling") || lowerMsg.contains("throttl") || lowerMsg.contains("rate limit") || status == 429) {
            return "TRYON_RATE_LIMITED";
        }
        if (status == 401 || status == 403) {
            return "TRYON_AUTH_FAILED";
        }
        if (status >= 500) {
            return "TRYON_UPSTREAM_ERROR";
        }
        if (status >= 400) {
            return "TRYON_BAD_REQUEST";
        }
        return "TRYON_FAILED";
    }

    private static Map<String, Object> parseQuietly(String body) {
        if (body == null || body.isBlank()) {
            return Map.of();
        }
        try {
            Map<String, Object> json = JsonUtil.fromJson(body, new TypeReference<>() {
            });
            return json == null ? Map.of() : json;
        } catch (Exception e) {
            return Map.of();
        }
    }

    private static String text(Object o) {
        return o == null ? "" : String.valueOf(o);
    }

    private static TryOnTaskState failed(String errorCode) {
        return new TryOnTaskState("FAILED", null, errorCode == null || errorCode.isBlank() ? "TRYON_FAILED" : errorCode);
    }

    private static boolean isTimeout(Throwable e) {
        Throwable t = e;
        while (t != null) {
            String name = t.getClass().getName();
            String msg = t.getMessage();
            if (name.contains("SocketTimeout") || name.contains("Timeout")
                    || (msg != null && msg.toLowerCase(Locale.ROOT).contains("timed out"))) {
                return true;
            }
            t = t.getCause();
        }
        return false;
    }

    private static boolean isNetwork(Throwable e) {
        Throwable t = e;
        while (t != null) {
            if (t instanceof java.io.IOException || t.getClass().getName().contains("Connect")) {
                return true;
            }
            t = t.getCause();
        }
        return false;
    }
}
