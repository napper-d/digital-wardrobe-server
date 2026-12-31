package com.digitalwardrobe.external;

import com.digitalwardrobe.common.JsonUtil;
import com.digitalwardrobe.config.AppProperties;
import com.digitalwardrobe.entity.TagOption;
import com.digitalwardrobe.mapper.TagOptionMapper;
import com.fasterxml.jackson.core.type.TypeReference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 阿里云百炼（DashScope）视觉理解接入：qwen4-max 识别衣物属性（OpenAI 兼容接口
 * {@code POST {DASHSCOPE_BASE_URL}/compatible-mode/v1/chat/completions}，请求体带 enable_thinking:false）。
 * 单次读取超时 14 秒，失败或超时最多重试 1 次（总耗时不超过 30 秒）；仍失败或免费额度用尽
 * （403 AllocationQuota.FreeTierOnly.）返回 recognized=false，由前端转手工填写，不阻塞录入，且额度错误不重试。
 * <p>
 * 结果解析：非法 JSON、缺少必要字段、置信度非数字时降级为 recognized=false；
 * 品类、子类、颜色、季节按 tag_option 种子字典校验与映射（如“浅蓝色”→“浅蓝”），
 * 无法映射到字典的值不作为建议值下发；子类必须属于识别出的品类。
 * <p>
 * 开发联调（app.dev-stub=true）时按图片内容哈希返回稳定的模拟识别结果。
 */
@Component
public class BailianRecognitionClient implements RecognitionClient {
    private static final Logger log = LoggerFactory.getLogger(BailianRecognitionClient.class);

    private static final String PROMPT = """
            请识别图片中主体衣物的属性，只输出一个 JSON 对象，不要输出 Markdown 代码块或任何解释文字。
            JSON 格式：{"品类":"品类","子类":"子类","颜色":"主色","季节":"季节","置信度":0.9}
            取值要求：
            - 品类从 [上装, 外套, 裤装, 裙装, 连体装, 套装与专用服装, 家居服, 鞋履, 配饰, 其他] 中选一个；
            - 子类必须与品类匹配：上装从[T恤,Polo衫,衬衣,毛衣,针织衫,针织开衫,卫衣,连帽卫衣,背心,吊带衫,打底衫,雪纺衫]选；外套从[羽绒服,棉服,保暖外套,呢大衣,风衣,西装外套,夹克,牛仔外套,皮衣,棒球服,飞行夹克,冲锋衣,防晒衣,抓绒外套,马甲,羽绒马甲,运动外套,雨衣]选；裤装从[牛仔裤,运动裤,卫裤,休闲裤,西裤,工装裤,束脚裤,阔腿裤,打底裤,瑜伽裤,骑行裤,短裤,牛仔短裤,运动短裤,西装短裤,背带裤]选；裙装从[半身裙,百褶裙,牛仔裙,A字裙,长裙,短裙]选；连体装从[连衣裙,针织连衣裙,衬衣裙,吊带连衣裙,背带裙,连体裤,连体短裤]选；套装与专用服装从[西装套装,运动套装,休闲套装,旗袍,汉服,礼服]选；家居服从[保暖内衣,秋衣,秋裤,睡衣,家居服]选；鞋履从[运动鞋,跑鞋,帆布鞋,板鞋,皮鞋,乐福鞋,高跟鞋,平底鞋,凉鞋,拖鞋,短靴,长靴,雪地靴]选；配饰从[围巾,丝巾,帽子,手套,袜子,领带,腰带]选；其他从[其他]选；
            - 颜色从 [黑色,白色,米色,浅米色,灰色,蓝色,浅蓝,藏青,绿色,薄荷绿,红色,粉色,黄色,棕色,卡其色,紫色,橙色,花色] 中选一个；
            - 季节可多选，取值只能来自 [春,夏,秋,冬]，多个季节连写，如"春秋"或"夏"；
            - 置信度为 0 到 1 之间的小数（数字，不是字符串）；
            - 无法判断的字段填空字符串或空数组。
            """;

    private final AppProperties props;
    private final TagOptionMapper tagOptionMapper;
    private final RestClient restClient;

    public BailianRecognitionClient(AppProperties props, TagOptionMapper tagOptionMapper) {
        this.props = props;
        this.tagOptionMapper = tagOptionMapper;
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
            // Base64 data URL 回退方式（STORAGE_PUBLIC_BASE_URL 未配置、图片地址非公网时使用）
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
        body.put("enable_thinking", false);
        body.put("max_tokens", 512);

        String base = props.getDashscope().getBaseUrl();
        if (base == null || base.isBlank()) {
            base = "https://dashscope.aliyuncs.com";
        }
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
            } catch (RestClientResponseException e) {
                long cost = System.currentTimeMillis() - start;
                String respBody = e.getResponseBodyAsString();
                int status = e.getStatusCode().value();
                if (isQuotaError(status, respBody)) {
                    log.warn("识别服务免费额度不足（status={}），按识别失败降级且不重试，耗时={}ms，转手工填写", status, cost);
                    return RecognitionResult.failed();
                }
                log.warn("识别调用失败 attempt={} 耗时={}ms status={}: {}", attempt + 1, cost, status, e.getMessage());
            } catch (Exception e) {
                long cost = System.currentTimeMillis() - start;
                log.warn("识别调用失败 attempt={} 耗时={}ms: {}", attempt + 1, cost, e.getMessage());
            }
            if (System.currentTimeMillis() - start > 28000) {
                break;
            }
        }
        log.warn("识别重试后仍失败，总耗时={}ms，转手工填写", System.currentTimeMillis() - start);
        return RecognitionResult.failed();
    }

    /** 免费额度用尽（403 AllocationQuota.FreeTierOnly.）判定：直接降级，不再重试。 */
    private static boolean isQuotaError(int status, String body) {
        if (body == null) {
            return false;
        }
        boolean quotaText = body.contains("AllocationQuota") || body.contains("FreeTierOnly");
        return quotaText && (status == 403 || status == 400 || status == 429);
    }

    @SuppressWarnings("unchecked")
    private static String extractContent(String resp) {
        Map<String, Object> json = JsonUtil.fromJson(resp == null ? "{}" : resp, new TypeReference<>() {
        });
        if (json == null) {
            throw new IllegalStateException("百炼返回为空");
        }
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

    /**
     * 解析模型输出并按 tag_option 字典校验：非法 JSON、缺字段、非数字置信度 → recognized=false；
     * 无法映射的字段不作为建议值下发，至少保留一项有效建议时 recognized=true。
     */
    RecognitionResult parseContent(String content) {
        if (content == null || content.isBlank()) {
            log.warn("识别结果为空");
            return RecognitionResult.failed();
        }
        int l = content.indexOf('{');
        int r = content.lastIndexOf('}');
        if (l < 0 || r <= l) {
            log.warn("识别结果不是 JSON 对象");
            return RecognitionResult.failed();
        }
        Map<String, Object> json;
        try {
            json = JsonUtil.fromJson(content.substring(l, r + 1), new TypeReference<>() {
            });
        } catch (Exception e) {
            log.warn("解析识别结果 JSON 失败: {}", e.getMessage());
            return RecognitionResult.failed();
        }
        if (json == null) {
            return RecognitionResult.failed();
        }

        // 兼容实测中文键（品类/子类/颜色/季节/置信度）与旧提示词英文键
        boolean hasCategory = hasAnyKey(json, "品类", "category");
        boolean hasSubcategory = hasAnyKey(json, "子类", "subcategory");
        boolean hasColor = hasAnyKey(json, "颜色", "primaryColor");
        boolean hasSeasons = hasAnyKey(json, "季节", "seasons");
        boolean hasConfidence = hasAnyKey(json, "置信度", "confidence");
        if (!hasCategory || !hasSubcategory || !hasColor || !hasSeasons || !hasConfidence) {
            log.warn("识别结果缺少必要字段 category={} subcategory={} color={} seasons={} confidence={}，转手工填写",
                    hasCategory, hasSubcategory, hasColor, hasSeasons, hasConfidence);
            return RecognitionResult.failed();
        }
        Object rawConfidence = firstPresent(json, "置信度", "confidence");
        Confidence confidence = parseConfidence(rawConfidence);
        if (confidence == null) {
            log.warn("识别结果置信度不是数字，转手工填写");
            return RecognitionResult.failed();
        }

        TagDictionary dict = loadDictionary();
        List<Suggestion> suggestions = new ArrayList<>();

        String category = dict.mapCategory(firstText(json, "品类", "category"));
        Float categoryConf = confidence.forField("category", "品类");
        if (category != null) {
            if (categoryConf == null) {
                return missingConfidence("品类");
            }
            suggestions.add(new Suggestion("品类", category, categoryConf));
        }
        String subcategory = dict.mapSubcategory(firstText(json, "子类", "subcategory"), category);
        Float subConf = confidence.forField("subcategory", "子类");
        if (subcategory != null) {
            if (subConf == null) {
                return missingConfidence("子类");
            }
            suggestions.add(new Suggestion("子类", subcategory, subConf));
        }
        String color = dict.mapColor(firstText(json, "颜色", "primaryColor"));
        Float colorConf = confidence.forField("primaryColor", "颜色");
        if (color != null) {
            if (colorConf == null) {
                return missingConfidence("颜色");
            }
            suggestions.add(new Suggestion("颜色", color, colorConf));
        }
        List<String> seasons = dict.mapSeasons(firstPresent(json, "季节", "seasons"));
        Float seasonConf = confidence.forField("seasons", "季节");
        if (!seasons.isEmpty()) {
            if (seasonConf == null) {
                return missingConfidence("季节");
            }
            suggestions.add(new Suggestion("季节", String.join("", seasons), seasonConf));
        }
        if (suggestions.isEmpty()) {
            log.warn("识别结果没有可映射到标签字典的建议值，转手工填写");
            return RecognitionResult.failed();
        }
        return new RecognitionResult(true, suggestions);
    }

    private static RecognitionResult missingConfidence(String field) {
        log.warn("识别结果缺少字段 {} 的置信度，转手工填写", field);
        return RecognitionResult.failed();
    }

    private static boolean hasAnyKey(Map<String, Object> json, String... keys) {
        for (String k : keys) {
            if (json.containsKey(k) && json.get(k) != null) {
                return true;
            }
        }
        return false;
    }

    private static Object firstPresent(Map<String, Object> json, String... keys) {
        for (String k : keys) {
            if (json.containsKey(k) && json.get(k) != null) {
                return json.get(k);
            }
        }
        return null;
    }

    private static String firstText(Map<String, Object> json, String... keys) {
        Object v = firstPresent(json, keys);
        if (v == null || v instanceof Map<?, ?> || v instanceof List<?>) {
            return null;
        }
        return String.valueOf(v);
    }

    /** 置信度：支持单个数字（应用到所有字段）或按字段给出的数字映射；任一非数字即判定失败。 */
    private static Confidence parseConfidence(Object raw) {
        if (raw instanceof Map<?, ?> m) {
            if (m.isEmpty()) {
                return null;
            }
            Map<String, Float> per = new HashMap<>();
            for (Map.Entry<?, ?> e : m.entrySet()) {
                Float v = numericConfidence(e.getValue());
                if (v == null) {
                    return null;
                }
                per.put(String.valueOf(e.getKey()), v);
            }
            return new Confidence(null, per);
        }
        Float scalar = numericConfidence(raw);
        return scalar == null ? null : new Confidence(scalar, null);
    }

    private static Float numericConfidence(Object o) {
        if (o == null || o instanceof Boolean || o instanceof Map<?, ?> || o instanceof List<?>) {
            return null;
        }
        try {
            double d;
            if (o instanceof Number n) {
                d = n.doubleValue();
            } else {
                String s = String.valueOf(o).trim();
                if (s.isEmpty()) {
                    return null;
                }
                d = Double.parseDouble(s);
            }
            if (Double.isNaN(d) || Double.isInfinite(d)) {
                return null;
            }
            return (float) Math.max(0d, Math.min(1d, d));
        } catch (Exception e) {
            return null;
        }
    }

    private record Confidence(Float scalar, Map<String, Float> perField) {
        Float forField(String enKey, String zhKey) {
            if (scalar != null) {
                return scalar;
            }
            if (perField == null) {
                return null;
            }
            Float v = perField.get(enKey);
            if (v == null) {
                v = perField.get(zhKey);
            }
            return v;
        }
    }

    private TagDictionary loadDictionary() {
        List<TagOption> all;
        try {
            all = tagOptionMapper.selectList(null);
        } catch (Exception e) {
            log.warn("读取标签字典失败: {}", e.getMessage());
            all = List.of();
        }
        Map<Integer, TagOption> byId = new HashMap<>();
        if (all != null) {
            for (TagOption t : all) {
                if (t != null && t.getTagId() != null) {
                    byId.put(t.getTagId(), t);
                }
            }
        }
        Set<String> categories = new HashSet<>();
        Map<String, Set<String>> subcategories = new HashMap<>();
        Set<String> colors = new HashSet<>();
        Set<String> seasons = new LinkedHashSet<>();
        if (all != null) {
            for (TagOption t : all) {
                if (t == null || t.getDimension() == null || t.getValue() == null || t.getValue().isBlank()) {
                    continue;
                }
                String value = t.getValue().trim();
                int dim = t.getDimension();
                if (dim == 1) {
                    categories.add(value);
                } else if (dim == 2) {
                    TagOption parent = t.getParentId() == null ? null : byId.get(t.getParentId());
                    if (parent != null && parent.getValue() != null) {
                        subcategories.computeIfAbsent(parent.getValue().trim(), k -> new HashSet<>()).add(value);
                    }
                } else if (dim == 3) {
                    colors.add(value);
                } else if (dim == 4) {
                    seasons.add(value);
                }
            }
        }
        return new TagDictionary(categories, subcategories, colors, seasons);
    }

    /** tag_option 种子字典：品类、子类（按品类）、颜色、季节，负责校验与常见别名映射。 */
    private record TagDictionary(Set<String> categories, Map<String, Set<String>> subcategories,
                                 Set<String> colors, Set<String> seasons) {
        private static final String[] SEASON_ORDER = {"春", "夏", "秋", "冬"};

        String mapCategory(String raw) {
            String s = normalize(raw);
            if (s == null) {
                return null;
            }
            if (categories.contains(s)) {
                return s;
            }
            String alias = switch (s) {
                case "上衣", "衣服", "上装类" -> "上装";
                case "裤子", "裤类", "下装", "下装裤" -> "裤装";
                case "裙子", "裙类" -> "裙装";
                case "连衣裙", "连体服", "连衣裤" -> "连体装";
                case "套装", "套装类", "专用服装", "正装" -> "套装与专用服装";
                case "家居", "家居装", "睡衣类" -> "家居服";
                case "鞋", "鞋子", "鞋类" -> "鞋履";
                case "饰品", "配件", "配饰类" -> "配饰";
                case "其它", "未知", "无法判断" -> "其他";
                default -> null;
            };
            return alias != null && categories.contains(alias) ? alias : null;
        }

        String mapSubcategory(String raw, String category) {
            if (category == null) {
                return null;
            }
            Set<String> options = subcategories.get(category);
            if (options == null || options.isEmpty()) {
                return null;
            }
            String s = normalize(raw);
            if (s == null) {
                return null;
            }
            if (options.contains(s)) {
                return s;
            }
            String alias = switch (s) {
                case "T恤衫", "T-shirt", "Tshirt", "t恤", "短袖T恤", "短袖" -> "T恤";
                case "polo衫", "POLO衫", "Polo" -> "Polo衫";
                case "衬衫", "衬衣类" -> "衬衣";
                case "大衣", "毛呢大衣", "呢子大衣", "呢大衣外套" -> "呢大衣";
                case "防晒服" -> "防晒衣";
                case "牛仔夹克", "牛仔衫", "丹宁外套" -> "牛仔外套";
                case "羽绒背心", "马甲背心", "背心马甲" -> "羽绒马甲";
                case "长裤" -> "休闲裤";
                case "直筒裤", "直筒牛仔裤", "直筒牛仔" -> "牛仔裤";
                case "阔腿长裤", "阔腿" -> "阔腿裤";
                case "半裙", "裙子", "裙" -> "半身裙";
                case "短袖连衣裙", "夏天连衣裙" -> "连衣裙";
                case "吊带裙" -> "吊带连衣裙";
                case "背心裙" -> "背带裙";
                case "连体衣", "连体服" -> "连体裤";
                case "睡衣裤", "睡衣套装" -> "睡衣";
                case "保暖衣", "保暖内衣裤" -> "保暖内衣";
                case "运动鞋类", "球鞋", "休闲鞋" -> "运动鞋";
                case "靴", "靴子" -> "短靴";
                case "雪地棉靴" -> "雪地靴";
                case "帽" -> "帽子";
                case "围脖" -> "围巾";
                case "腰饰", "皮带" -> "腰带";
                case "长袜", "短袜" -> "袜子";
                case "雪纺衬衫" -> "雪纺衫";
                case "吊带背心", "吊带" -> "吊带衫";
                case "打底" -> "打底衫";
                default -> null;
            };
            return alias != null && options.contains(alias) ? alias : null;
        }

        String mapColor(String raw) {
            String s = normalize(raw);
            if (s == null) {
                return null;
            }
            if (colors.contains(s)) {
                return s;
            }
            // “浅蓝色”→“浅蓝”、“藏青色”→“藏青”等去掉“色”后缀再匹配
            if (s.endsWith("色") && s.length() > 1) {
                String base = s.substring(0, s.length() - 1);
                if (colors.contains(base)) {
                    return base;
                }
            }
            String alias = switch (s) {
                case "白", "纯白", "奶白", "奶白色", "乳白", "乳白色", "象牙白", "米白", "米白色", "本白", "雪白" -> "白色";
                case "黑", "纯黑", "炭黑", "墨黑", "黑色系" -> "黑色";
                case "杏色", "奶茶色", "奶油色", "浅驼色" -> "米色";
                case "燕麦色", "浅杏色", "浅米" -> "浅米色";
                case "浅灰", "深灰", "银灰", "花灰", "烟灰", "炭灰", "灰色系" -> "灰色";
                case "天蓝", "天蓝色", "宝蓝", "宝蓝色", "湖蓝", "牛仔蓝", "雾霾蓝", "深蓝", "深蓝色", "浅蓝色系" -> "蓝色";
                case "藏青色", "海军蓝", "深藏青", "navy", "Navy" -> "藏青";
                case "浅绿色", "浅绿", "草绿", "军绿", "墨绿", "豆绿", "牛油果绿", "绿色系" -> "绿色";
                case "薄荷绿色", "薄荷", "浅薄荷绿" -> "薄荷绿";
                case "大红", "酒红", "酒红色", "暗红", "砖红", "浅红", "红色系", "红" -> "红色";
                case "浅粉", "浅粉色", "粉红", "粉红色", "桃粉", "樱花粉", "粉色系" -> "粉色";
                case "浅黄", "浅黄色", "姜黄", "鹅黄", "明黄", "黄色系", "黄" -> "黄色";
                case "咖啡色", "褐色", "深棕", "浅棕", "焦糖色", "棕色系", "棕" -> "棕色";
                case "卡其", "浅卡其", "卡其色系" -> "卡其色";
                case "浅紫", "浅紫色", "紫罗兰", "紫色系", "紫" -> "紫色";
                case "橘色", "橘红", "橙色系", "橘" -> "橙色";
                case "碎花", "印花", "格子", "条纹", "花色系", "图案", "多色" -> "花色";
                default -> null;
            };
            return alias != null && colors.contains(alias) ? alias : null;
        }

        List<String> mapSeasons(Object raw) {
            if (raw == null || seasons.isEmpty()) {
                return List.of();
            }
            StringBuilder text = new StringBuilder();
            if (raw instanceof List<?> list) {
                for (Object o : list) {
                    if (o != null) {
                        text.append(String.valueOf(o)).append(',');
                    }
                }
            } else {
                text.append(raw);
            }
            String s = text.toString();
            if (s.isBlank()) {
                return List.of();
            }
            LinkedHashSet<String> result = new LinkedHashSet<>();
            if (s.contains("四季") || s.contains("全年") || s.toLowerCase(Locale.ROOT).contains("all")) {
                for (String season : SEASON_ORDER) {
                    if (seasons.contains(season)) {
                        result.add(season);
                    }
                }
                for (String season : seasons) {
                    result.add(season);
                }
                return new ArrayList<>(result);
            }
            // 先按字典中标准顺序匹配单字季节（兼容 "春秋"、"春、秋"、["春","秋"] 等写法），再补充其他字典值
            for (String season : SEASON_ORDER) {
                if (seasons.contains(season) && s.contains(season)) {
                    result.add(season);
                }
            }
            for (String season : seasons) {
                if (!result.contains(season) && s.contains(season)) {
                    result.add(season);
                }
            }
            return new ArrayList<>(result);
        }

        private static String normalize(String raw) {
            if (raw == null) {
                return null;
            }
            String s = raw.trim();
            if (s.isEmpty()) {
                return null;
            }
            return s.replaceAll("\\s+", "");
        }
    }

    private RecognitionResult stub(byte[] imageBytes) {
        int h = Math.abs(java.util.Arrays.hashCode(imageBytes == null ? new byte[0] : imageBytes));
        String[][] pairs = {{"上装", "衬衣"}, {"裤装", "牛仔裤"}, {"鞋履", "板鞋"}, {"外套", "风衣"},
                {"上装", "卫衣"}, {"上装", "T恤"}, {"裤装", "休闲裤"}, {"鞋履", "运动鞋"},
                {"裙装", "半身裙"}, {"连体装", "连衣裙"}, {"外套", "羽绒服"}, {"裤装", "短裤"}};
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
