package com.digitalwardrobe.external;

import com.digitalwardrobe.common.JsonUtil;
import com.digitalwardrobe.config.AppProperties;
import com.fasterxml.jackson.core.type.TypeReference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 阿里云百炼虚拟试衣（AI 试衣，aitryon）异步任务接入：
 * 提交：POST {base}/api/v1/services/aigc/image2image/image-synthesis/（X-DashScope-Async: enable）
 * 查询：GET  {base}/api/v1/tasks/{task_id}
 * 提交/查询读取超时 25 秒；超时抛 TryOnException(timeout=true)，由业务层转入“状态待确认”，不自动重新提交。
 */
@Component
public class BailianTryOnClient implements TryOnClient {
    private static final Logger log = LoggerFactory.getLogger(BailianTryOnClient.class);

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
        body.put("model", props.getDashscope().getTryonModel());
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
            log.info("试穿任务提交成功 requestId={} taskId={}", submit.requestId(), taskId);
            return taskId;
        } catch (TryOnException e) {
            throw e;
        } catch (Exception e) {
            boolean timeout = isTimeout(e);
            log.warn("试穿任务提交失败 timeout={} requestId={}: {}", timeout, submit.requestId(), e.getMessage());
            throw new TryOnException(timeout, timeout ? "TRYON_SUBMIT_TIMEOUT" : "TRYON_SUBMIT_FAILED", e.getMessage());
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
                    Object url = output.get("image_url");
                    if (url == null || String.valueOf(url).isBlank()) {
                        return new TryOnTaskState("FAILED", null, "RESULT_MISSING");
                    }
                    return new TryOnTaskState("SUCCEEDED", String.valueOf(url), null);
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
