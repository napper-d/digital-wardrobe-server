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
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 阿里云百炼（DashScope）视觉模型接入：qwen-vl-max 识别衣物属性。
 * 单次读取超时 14 秒，失败或超时重试一次（总耗时不超过 30 秒）；仍失败返回 recognized=false，由前端转手工填写。
 * 开发联调（app.dev-stub=true）时按图片内容哈希返回稳定的模拟识别结果。
 */
@Component
public class BailianRecognitionClient implements RecognitionClient {
    private static final Logger log = LoggerFactory.getLogger(BailianRecognitionClient.class);

    private static final String PROMPT = """
            请识别图片中主体衣物的属性，只输出一个 JSON 对象，不要输出 Markdown 代码块或任何解释文字。
            JSON 格式：{"category":"品类","subcategory":"子类","primaryColor":"主色","seasons":["春"],"confidence":{"category":0.9,"subcategory":0.8,"primaryColor":0.85,"seasons":0.7}}
            取值要求：
            - category 从 [外套, 上装, 下装, 鞋履, 配饰] 中选一个；
            - subcategory 必须与 category 匹配：外套从[风衣,夹克,羽绒服,大衣,西装外套]选；上装从[衬衫,T恤,卫衣,毛衣,针织衫,背心]选；下装从[直筒牛仔裤,牛仔裤,长裤,休闲裤,西裤,短裤,半身裙,阔腿裤]选；鞋履从[板鞋,运动鞋,皮鞋,靴子,凉鞋,帆布鞋]选；配饰从[帽子,围巾,背包,腰带]选；
            - primaryColor 从 [黑色,白色,米色,浅米色,灰色,蓝色,浅蓝,藏青,绿色,薄荷绿,红色,粉色,黄色,棕色,卡其色,紫色,橙色,花色] 中选一个；
            - seasons 可多选，取值只能来自 [春,夏,秋,冬]；
            - confidence 为 0 到 1 之间的小数；
            - 无法判断的字段填空字符串或空数组。
            """;

    private final AppProperties props;
    private final RestClient restClient;

    public BailianRecognitionClient(AppProperties props) {
        this.props = props;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(5));
        factory.setReadTimeout(Duration.ofSeconds(14));
        this.restClient = RestClient.builder().requestFactory(factory).build();
    }

    @Override
    public RecognitionResult recognize(byte[] imageBytes, String contentType, String publicUrl) {
        long start = System.currentTimeMillis();
        if (props.isDevStub()) {
            return stub(imageBytes);
        }
        String apiKey = props.getDashscope().getApiKey();
        if (apiKey == null || apiKey.isBlank()) {
            log.error("未配置 DASHSCOPE_API_KEY，识别失败转手工填写");
            return RecognitionResult.failed();
        }
        String imageRef;
        if (publicUrl != null && !publicUrl.isBlank()) {
            imageRef = publicUrl;
        } else if (imageBytes != null && imageBytes.length > 0) {
            String mime = (contentType == null || contentType.isBlank()) ? "image/jpeg" : contentType;
            imageRef = "data:" + mime + ";base64," + Base64.getEncoder().encodeToString(imageBytes);
        } else {
            return RecognitionResult.failed();
        }

        Map<String, Object> imagePart = Map.of("type", "image_url", "image_url", Map.of("url", imageRef));
        Map<String, Object> textPart = Map.of("type", "text", "text", PROMPT);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", props.getDashscope().getVisionModel());
        body.put("messages", List.of(
                Map.of("role", "system", "content", "你是专业的服装属性识别助手，只输出 JSON。"),
                Map.of("role", "user", "content", List.of(imagePart, textPart))));
        body.put("temperature", 0.1);
        body.put("max_tokens", 512);

        String base = props.getDashscope().getBaseUrl();
        if (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        String url = base + "/compatible-mode/v1/chat/completions";

        for (int attempt = 0; attempt < 2; attempt++) {
            try {
                String resp = restClient.post().uri(url)
                        .header("Authorization", "Bearer " + apiKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(JsonUtil.toJson(body))
                        .retrieve()
                        .body(String.class);
                String content = extractContent(resp);
                RecognitionResult parsed = parseContent(content);
                long cost = System.currentTimeMillis() - start;
                log.info("识别调用完成 attempt={} 耗时={}ms recognized={} suggestions={}", attempt + 1, cost,
                        parsed.recognized(), parsed.suggestions().size());
                if (parsed.recognized()) {
                    return parsed;
                }
            } catch (Exception e) {
                long cost = System.currentTimeMillis() - start;
                log.warn("识别调用失败 attempt={} 耗时={}ms: {}", attempt + 1, cost, e.getMessage());
                if (cost > 28000) {
                    break;
                }
            }
        }
        log.warn("识别重试后仍失败，总耗时={}ms，转手工填写", System.currentTimeMillis() - start);
        return RecognitionResult.failed();
    }

    @SuppressWarnings("unchecked")
    private static String extractContent(String resp) {
        Map<String, Object> json = JsonUtil.fromJson(resp == null ? "{}" : resp, new TypeReference<>() {
        });
        Object choices = json.get("choices");
        if (!(choices instanceof List<?> cl) || cl.isEmpty()) {
            throw new IllegalStateException("百炼返回缺少 choices");
        }
        Object msg = ((Map<String, Object>) cl.get(0)).get("message");
        Object content = msg instanceof Map<?, ?> m ? ((Map<String, Object>) m).get("content") : null;
        if (content instanceof String s) {
            return s;
        }
        if (content instanceof List<?> parts) {
            StringBuilder sb = new StringBuilder();
            for (Object p : parts) {
                if (p instanceof Map<?, ?> pm && pm.get("text") != null) {
                    sb.append(pm.get("text"));
                }
            }
            return sb.toString();
        }
        return "";
    }

    private static RecognitionResult parseContent(String content) {
        if (content == null) {
            return RecognitionResult.failed();
        }
        int l = content.indexOf('{');
        int r = content.lastIndexOf('}');
        if (l < 0 || r <= l) {
            return RecognitionResult.failed();
        }
        try {
            Map<String, Object> json = JsonUtil.fromJson(content.substring(l, r + 1), new TypeReference<>() {
            });
            Map<String, Object> conf = json.get("confidence") instanceof Map<?, ?> m
                    ? (Map<String, Object>) m : Map.of();
            List<Suggestion> suggestions = new ArrayList<>();
            addIfPresent(suggestions, "品类", json.get("category"), conf.get("category"));
            addIfPresent(suggestions, "子类", json.get("subcategory"), conf.get("subcategory"));
            addIfPresent(suggestions, "颜色", json.get("primaryColor"), conf.get("primaryColor"));
            Object seasons = json.get("seasons");
            if (seasons instanceof List<?> sl) {
                StringBuilder sb = new StringBuilder();
                for (Object s : sl) {
                    if (s != null && !String.valueOf(s).isBlank()) {
                        sb.append(String.valueOf(s).trim());
                    }
                }
                if (!sb.isEmpty()) {
                    suggestions.add(new Suggestion("季节", sb.toString(), confFloat(conf.get("seasons"), 0.7f)));
                }
            }
            return new RecognitionResult(!suggestions.isEmpty(), suggestions);
        } catch (Exception e) {
            log.warn("解析识别结果失败: {}", e.getMessage());
            return RecognitionResult.failed();
        }
    }

    private static void addIfPresent(List<Suggestion> list, String field, Object value, Object confidence) {
        if (value != null && !String.valueOf(value).isBlank()) {
            list.add(new Suggestion(field, String.valueOf(value).trim(), confFloat(confidence, 0.75f)));
        }
    }

    private static float confFloat(Object o, float def) {
        try {
            float f = Float.parseFloat(String.valueOf(o));
            return Math.max(0f, Math.min(1f, f));
        } catch (Exception e) {
            return def;
        }
    }

    private RecognitionResult stub(byte[] imageBytes) {
        int h = Math.abs(java.util.Arrays.hashCode(imageBytes == null ? new byte[0] : imageBytes));
        String[][] pairs = {{"上装", "衬衫"}, {"下装", "直筒牛仔裤"}, {"鞋履", "板鞋"}, {"外套", "风衣"},
                {"上装", "卫衣"}, {"上装", "T恤"}, {"下装", "长裤"}, {"鞋履", "运动鞋"}};
        String[] colors = {"白色", "黑色", "米色", "浅蓝", "薄荷绿", "灰色", "卡其色"};
        String[][] seasons = {{"春", "秋"}, {"夏"}, {"冬"}, {"春", "秋", "冬"}};
        String[] pair = pairs[h % pairs.length];
        String color = colors[(h / 7) % colors.length];
        String[] season = seasons[(h / 13) % seasons.length];
        List<Suggestion> list = List.of(
                new Suggestion("品类", pair[0], 0.86f + (h % 9) / 100f),
                new Suggestion("子类", pair[1], 0.78f + (h % 9) / 100f),
                new Suggestion("颜色", color, 0.74f + (h % 9) / 100f),
                new Suggestion("季节", String.join("", season), 0.66f + (h % 9) / 100f));
        log.info("[dev-stub] 识别结果: {} {} {}", pair[0], pair[1], color);
        return new RecognitionResult(true, list);
    }
}
