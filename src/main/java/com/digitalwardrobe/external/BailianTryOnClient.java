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
import java.util.concurrent.ConcurrentHashMap;

/**
 * 阿里云百炼虚拟试衣异步任务接入：
 * 1）AI 试衣（aitryon 系列）：
 * 提交：POST {base}/api/v1/services/aigc/image2image/image-synthesis/（X-DashScope-Async: enable）
 * 查询：GET  {base}/api/v1/tasks/{task_id}
 * 2）千问图像生成与编辑（qwen-image 系列，如 qwen-image-2.1-turbo）：
 * 提交：POST {base}/api/v1/services/aigc/image-generation/generation（X-DashScope-Async: enable）
 * 查询：GET  {base}/api/v1/tasks/{task_id}
 * 本地图片地址（127.0.0.1/localhost）由服务端读取后转 Base64 data URL 传入，无需公网图片地址。
 * 提交/查询读取超时 25 秒；超时抛 TryOnException(timeout=true)，由业务层转入“状态待确认”，不自动重新提交。
 */
@Component
public class BailianTryOnClient implements TryOnClient {
    private static final Logger log = LoggerFactory.getLogger(BailianTryOnClient.class);
    private static final long BASE64_SOFT_LIMIT = 6L * 1024 * 1024;

    private final AppProperties props;
    private final RestClient submitClient;
    private final RestClient queryClient;
    private final Map<String, Integer> stubPolls = new ConcurrentHashMap<>();

    public BailianTryOnClient(AppProperties props) {
        this.props = props;
        SimpleClientHttpRequestFactory submitFactory = new SimpleClientHttpRequestFactory();
        submitFactory.setConnectTimeout(Duration.ofSeconds(5));
        submitFactory.setReadTimeout(Duration.ofSeconds(25));
        this.submitClient = RestClient.builder().requestFactory(submitFactory).build();

        SimpleClientHttpRequestFactory queryFactory = new SimpleClientHttpRequestFactory();
        queryFactory.setConnectTimeout(Duration.ofSeconds(5));
        queryFactory.setReadTimeout(Duration.ofSeconds(10));
        this.queryClient = RestClient.builder().requestFactory(queryFactory).build();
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

    private static boolean isQwenImage(String model) {
        return model != null && model.toLowerCase(Locale.ROOT).contains("qwen-image");
    }

    @Override
    public String submit(TryOnSubmit submit) {
        if (props.isDevStub()) {
            stubPolls.put(submit.requestId(), 0);
            String taskId = "stub-" + submit.requestId();
            log.info("[dev-stub] 试穿提交 requestId={} -> {}", submit.requestId(), taskId);
            return taskId;
        }
        String key = apiKey();
        if (key == null || key.isBlank()) {
            throw new TryOnException(false, "TRYON_NOT_CONFIGURED", "未配置 DASHSCOPE_API_KEY");
        }
        if (submit.personImageUrl() == null || submit.personImageUrl().isBlank()) {
            throw new TryOnException(false, "TRYON_INPUT_MISSING", "人体照片缺少可访问地址");
        }
        String model = model();
        if (isQwenImage(model)) {
            return submitQwenImage(submit, key, model);
        }
        String top = null;
        String bottom = null;
        for (Garment g : submit.garments()) {
            if (g.url() == null || g.url().isBlank()) {
                continue;
            }
            if ("上装".equals(g.slot()) && top == null) {
                top = g.url();
            } else if ("下装".equals(g.slot()) && bottom == null) {
                bottom = g.url();
            } else if ("外套".equals(g.slot()) && top == null) {
                top = g.url();
            }
        }
        if (top == null && bottom == null) {
            throw new TryOnException(false, "TRYON_INPUT_MISSING", "缺少可试穿的上装或下装");
        }
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("person_image_url", submit.personImageUrl());
        if (top != null) {
            input.put("top_garment_url", top);
        }
        if (bottom != null) {
            input.put("bottom_garment_url", bottom);
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", model);
        body.put("input", input);
        body.put("parameters", Map.of("restore_face", false));
        try {
            String resp = submitClient.post().uri(base() + "/api/v1/services/aigc/image2image/image-synthesis/")
                    .header("Authorization", "Bearer " + key)
                    .header("X-DashScope-Async", "enable")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(JsonUtil.toJson(body))
                    .retrieve()
                    .body(String.class);
            Map<String, Object> json = JsonUtil.fromJson(resp == null ? "{}" : resp, new TypeReference<>() {
            });
            Object output = json.get("output");
            String taskId = output instanceof Map<?, ?> m && m.get("task_id") != null ? String.valueOf(m.get("task_id")) : null;
            if (taskId == null || taskId.isBlank()) {
                String msg = json.get("message") == null ? "试穿服务未返回任务号" : String.valueOf(json.get("message"));
                throw new TryOnException(false, String.valueOf(json.getOrDefault("code", "TRYON_SUBMIT_FAILED")), msg);
            }
            log.info("试穿任务提交成功 requestId={} model={} taskId={}", submit.requestId(), model, taskId);
            return taskId;
        } catch (TryOnException e) {
            throw e;
        } catch (Exception e) {
            boolean timeout = isTimeout(e);
            log.warn("试穿任务提交失败 timeout={} requestId={}: {}", timeout, submit.requestId(), e.getMessage());
            throw new TryOnException(timeout, timeout ? "TRYON_SUBMIT_TIMEOUT" : "TRYON_SUBMIT_FAILED", e.getMessage());
        }
    }

    /**
     * 千问图像生成与编辑模型（图生图）：把人物照与衣物图作为参考图，按试穿指令生成效果图。
     * 图生图支持 Base64 data URL，本地存储的图片由服务端读取后直接随请求提交。
     */
    private String submitQwenImage(TryOnSubmit submit, String key, String model) {
        String personRef = imageRef(submit.personImageUrl());
        if (personRef == null) {
            throw new TryOnException(false, "TRYON_INPUT_MISSING", "人体照片读取失败");
        }
        List<Object> content = new ArrayList<>();
        content.add(Map.of("image", personRef));
        StringBuilder prompt = new StringBuilder("图1是人物全身照。");
        int index = 2;
        for (Garment g : submit.garments()) {
            if (g.url() == null || g.url().isBlank()) {
                continue;
            }
            String ref = imageRef(g.url());
            if (ref == null) {
                continue;
            }
            content.add(Map.of("image", ref));
            prompt.append("图").append(index++).append("是").append(g.slot()).append("衣物。");
        }
        if (index == 2) {
            throw new TryOnException(false, "TRYON_INPUT_MISSING", "缺少可试穿的上装或下装");
        }
        prompt.append("请让人物换上上述参考图中的衣物，保持人物面部五官、发型、姿势、体型、肤色和背景环境不变，")
                .append("衣物的款式、颜色、图案和质感与参考图一致，生成真实自然的全身试穿效果照片；")
                .append("未提供参考图的部位保持人物原有穿着。");
        content.add(Map.of("text", prompt.toString()));

        Map<String, Object> message = new LinkedHashMap<>();
        message.put("role", "user");
        message.put("content", content);
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("messages", List.of(message));
        Map<String, Object> parameters = new LinkedHashMap<>();
        parameters.put("prompt_extend", false);
        parameters.put("n", 1);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", model);
        body.put("input", input);
        body.put("parameters", parameters);
        try {
            String resp = submitClient.post().uri(base() + "/api/v1/services/aigc/image-generation/generation")
                    .header("Authorization", "Bearer " + key)
                    .header("X-DashScope-Async", "enable")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(JsonUtil.toJson(body))
                    .retrieve()
                    .body(String.class);
            Map<String, Object> json = JsonUtil.fromJson(resp == null ? "{}" : resp, new TypeReference<>() {
            });
            Object output = json.get("output");
            String taskId = output instanceof Map<?, ?> m && m.get("task_id") != null ? String.valueOf(m.get("task_id")) : null;
            if (taskId == null || taskId.isBlank()) {
                String msg = json.get("message") == null ? "试穿服务未返回任务号" : String.valueOf(json.get("message"));
                throw new TryOnException(false, String.valueOf(json.getOrDefault("code", "TRYON_SUBMIT_FAILED")), msg);
            }
            log.info("试穿任务提交成功 requestId={} model={} taskId={} 参考图数={}", submit.requestId(), model, taskId,
                    index - 1);
            return taskId;
        } catch (TryOnException e) {
            throw e;
        } catch (Exception e) {
            boolean timeout = isTimeout(e);
            log.warn("试穿任务提交失败 timeout={} requestId={}: {}", timeout, submit.requestId(), e.getMessage());
            throw new TryOnException(timeout, timeout ? "TRYON_SUBMIT_TIMEOUT" : "TRYON_SUBMIT_FAILED", e.getMessage());
        }
    }

    /**
     * 把图片地址转为图生图接口可接受的引用：
     * 公网地址直接使用；本地回环地址（本地对象存储）读取字节后转为 data URL。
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
                log.warn("读取本地图片失败 status={} url={}", resp.statusCode(), url);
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
            log.warn("读取本地图片异常 url={}: {}", url, e.getMessage());
            return null;
        }
    }

    @Override
    public TryOnTaskState query(String requestId, String externalTaskId) {
        if (props.isDevStub() || (externalTaskId != null && externalTaskId.startsWith("stub-"))) {
            int n = stubPolls.merge(requestId, 1, Integer::sum);
            if (n < 2) {
                return new TryOnTaskState("RUNNING", null, null);
            }
            return new TryOnTaskState("SUCCEEDED", "stub://placeholder/" + requestId, null);
        }
        String key = apiKey();
        if (key == null || key.isBlank()) {
            throw new TryOnException(false, "TRYON_NOT_CONFIGURED", "未配置 DASHSCOPE_API_KEY");
        }
        if (externalTaskId == null || externalTaskId.isBlank()) {
            return new TryOnTaskState("FAILED", null, "TRYON_TASK_MISSING");
        }
        try {
            String resp = queryClient.get().uri(base() + "/api/v1/tasks/{taskId}", externalTaskId)
                    .header("Authorization", "Bearer " + key)
                    .retrieve()
                    .body(String.class);
            Map<String, Object> json = JsonUtil.fromJson(resp == null ? "{}" : resp, new TypeReference<>() {
            });
            Object outputObj = json.get("output");
            if (!(outputObj instanceof Map<?, ?> output)) {
                return new TryOnTaskState("RUNNING", null, null);
            }
            String status = output.get("task_status") == null ? "" : String.valueOf(output.get("task_status"));
            switch (status) {
                case "SUCCEEDED" -> {
                    String url = resultImageOf(output);
                    if (url == null || url.isBlank()) {
                        return new TryOnTaskState("FAILED", null, "RESULT_MISSING");
                    }
                    return new TryOnTaskState("SUCCEEDED", url, null);
                }
                case "FAILED", "CANCELED", "UNKNOWN" -> {
                    String code = output.get("code") == null ? "TRYON_FAILED" : String.valueOf(output.get("code"));
                    return new TryOnTaskState("FAILED", null, code.length() > 48 ? code.substring(0, 48) : code);
                }
                default -> {
                    return new TryOnTaskState("RUNNING", null, null);
                }
            }
        } catch (Exception e) {
            boolean timeout = isTimeout(e);
            log.warn("试穿任务查询失败 timeout={} taskId={}: {}", timeout, externalTaskId, e.getMessage());
            throw new TryOnException(timeout, timeout ? "TRYON_QUERY_TIMEOUT" : "TRYON_QUERY_FAILED", e.getMessage());
        }
    }

    /**
     * 兼容两种结果格式：aitryon 的 output.image_url；qwen-image 的 output.choices[].message.content[].image。
     */
    private static String resultImageOf(Map<?, ?> output) {
        Object url = output.get("image_url");
        if (url != null && !String.valueOf(url).isBlank()) {
            return String.valueOf(url);
        }
        Object choices = output.get("choices");
        if (choices instanceof List<?> list) {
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
                    if (p instanceof Map<?, ?> pm && pm.get("image") != null && !String.valueOf(pm.get("image")).isBlank()) {
                        return String.valueOf(pm.get("image"));
                    }
                }
            }
        }
        return null;
    }

    private static boolean isTimeout(Throwable e) {
        Throwable t = e;
        while (t != null) {
            String name = t.getClass().getName();
            if (name.contains("SocketTimeout") || name.contains("Timeout")) {
                return true;
            }
            t = t.getCause();
        }
        return false;
    }
}
