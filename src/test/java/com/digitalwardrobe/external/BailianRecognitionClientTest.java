package com.digitalwardrobe.external;

import com.digitalwardrobe.config.AppProperties;
import com.digitalwardrobe.entity.TagOption;
import com.digitalwardrobe.mapper.TagOptionMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 识别结果解析与标签字典映射单元测试（对应 docs/外部服务接入说明.md 第 4 节）。
 */
class BailianRecognitionClientTest {

    private BailianRecognitionClient client;

    @BeforeEach
    void setUp() {
        TagOptionMapper mapper = mock(TagOptionMapper.class);
        when(mapper.selectList(isNull())).thenReturn(seedTags());
        client = new BailianRecognitionClient(new AppProperties(), mapper);
    }

    @Test
    void parsesChineseKeysAndMapsToDictionary() {
        String content = "{\"品类\":\"上装\",\"子类\":\"T恤\",\"颜色\":\"浅蓝色\",\"季节\":\"春夏\",\"置信度\":0.92}";
        RecognitionClient.RecognitionResult r = client.parseContent(content);
        assertTrue(r.recognized());
        Map<String, String> values = values(r);
        assertEquals("上装", values.get("品类"));
        assertEquals("T恤", values.get("子类"));
        assertEquals("浅蓝", values.get("颜色"));
        assertEquals("春夏", values.get("季节"));
        assertEquals(4, r.suggestions().size());
        for (RecognitionClient.Suggestion s : r.suggestions()) {
            assertEquals(0.92f, s.confidence(), 0.0001f);
        }
    }

    @Test
    void acceptsEnglishKeysAndPerFieldConfidenceMap() {
        String content = "{\"category\":\"鞋履\",\"subcategory\":\"运动鞋\",\"primaryColor\":\"白色\","
                + "\"seasons\":[\"春\",\"秋\",\"春\"],\"confidence\":{\"category\":0.9,\"subcategory\":0.8,"
                + "\"primaryColor\":0.7,\"seasons\":0.6}}";
        RecognitionClient.RecognitionResult r = client.parseContent(content);
        assertTrue(r.recognized());
        Map<String, String> values = values(r);
        assertEquals("鞋履", values.get("品类"));
        assertEquals("运动鞋", values.get("子类"));
        assertEquals("白色", values.get("颜色"));
        assertEquals("春秋", values.get("季节"));
    }

    @Test
    void invalidJsonDegradesToManual() {
        assertFalse(client.parseContent("not json").recognized());
        assertFalse(client.parseContent("{broken").recognized());
        assertFalse(client.parseContent("").recognized());
        assertFalse(client.parseContent(null).recognized());
    }

    @Test
    void missingFieldDegradesToManual() {
        assertFalse(client.parseContent("{\"品类\":\"上装\",\"子类\":\"T恤\",\"颜色\":\"白色\"}").recognized());
        assertFalse(client.parseContent("{\"品类\":\"上装\",\"子类\":\"T恤\",\"颜色\":\"白色\",\"季节\":\"春\","
                + "\"置信度\":null}").recognized());
    }

    @Test
    void nonNumericConfidenceDegradesToManual() {
        assertFalse(client.parseContent("{\"品类\":\"上装\",\"子类\":\"T恤\",\"颜色\":\"白色\",\"季节\":\"春\","
                + "\"置信度\":\"高\"}").recognized());
        assertFalse(client.parseContent("{\"品类\":\"上装\",\"子类\":\"T恤\",\"颜色\":\"白色\",\"季节\":\"春\","
                + "\"置信度\":true}").recognized());
        assertFalse(client.parseContent("{\"品类\":\"上装\",\"子类\":\"T恤\",\"颜色\":\"白色\",\"季节\":\"春\","
                + "\"confidence\":{\"品类\":0.9,\"子类\":\"高\"}}").recognized());
    }

    @Test
    void unmappableFieldsAreDroppedAndSubcategoryMustMatchCategory() {
        // 子类“风衣”属于外套，不属于上装 → 丢弃；颜色“荧光粉”不在字典 → 丢弃
        String content = "{\"品类\":\"上装\",\"子类\":\"风衣\",\"颜色\":\"荧光粉\",\"季节\":\"春\",\"置信度\":0.8}";
        RecognitionClient.RecognitionResult r = client.parseContent(content);
        assertTrue(r.recognized());
        Map<String, String> values = values(r);
        assertEquals("上装", values.get("品类"));
        assertEquals("春", values.get("季节"));
        assertFalse(values.containsKey("子类"));
        assertFalse(values.containsKey("颜色"));
        assertEquals(2, r.suggestions().size());
    }

    @Test
    void noMappableSuggestionDegradesToManual() {
        String content = "{\"品类\":\"电子产品\",\"子类\":\"手机\",\"颜色\":\"透明\",\"季节\":\"未知\",\"置信度\":0.8}";
        assertFalse(client.parseContent(content).recognized());
    }

    @Test
    void colorAndSubcategoryAliasesMapToSeedValues() {
        String content = "{\"品类\":\"下装\",\"子类\":\"直筒裤\",\"颜色\":\"藏青色\",\"季节\":[\"秋\",\"冬\"],\"置信度\":0.75}";
        RecognitionClient.RecognitionResult r = client.parseContent(content);
        assertTrue(r.recognized());
        Map<String, String> values = values(r);
        assertEquals("裤装", values.get("品类"));
        assertEquals("牛仔裤", values.get("子类"));
        assertEquals("藏青", values.get("颜色"));
        assertEquals("秋冬", values.get("季节"));
    }

    @Test
    void recognizesTenCategoryDictionary() {
        String content = "{\"品类\":\"连体装\",\"子类\":\"连衣裙\",\"颜色\":\"蓝色\",\"季节\":\"夏\",\"置信度\":0.9}";
        RecognitionClient.RecognitionResult r = client.parseContent(content);
        assertTrue(r.recognized());
        assertEquals("连体装", values(r).get("品类"));
        assertEquals("连衣裙", values(r).get("子类"));

        String skirt = "{\"品类\":\"裙装\",\"子类\":\"A字裙\",\"颜色\":\"黑色\",\"季节\":\"春秋\",\"置信度\":0.8}";
        RecognitionClient.RecognitionResult r2 = client.parseContent(skirt);
        assertTrue(r2.recognized());
        assertEquals("裙装", values(r2).get("品类"));
        assertEquals("A字裙", values(r2).get("子类"));

        String coat = "{\"品类\":\"外套\",\"子类\":\"大衣\",\"颜色\":\"卡其色\",\"季节\":\"冬\",\"置信度\":0.85}";
        RecognitionClient.RecognitionResult r3 = client.parseContent(coat);
        assertTrue(r3.recognized());
        assertEquals("呢大衣", values(r3).get("子类"));

        // 子类必须属于对应品类：半身裙不属于上装
        String mismatch = "{\"品类\":\"上装\",\"子类\":\"半身裙\",\"颜色\":\"白色\",\"季节\":\"夏\",\"置信度\":0.8}";
        RecognitionClient.RecognitionResult r4 = client.parseContent(mismatch);
        assertTrue(r4.recognized());
        assertFalse(values(r4).containsKey("子类"));
    }

    private static Map<String, String> values(RecognitionClient.RecognitionResult r) {
        Map<String, String> m = new java.util.HashMap<>();
        for (RecognitionClient.Suggestion s : r.suggestions()) {
            m.put(s.fieldName(), s.suggestedValue());
        }
        return m;
    }

    /** 与 db/02-data.sql 一致的标签字典种子数据（10 个品类、91 个子类）。 */
    private static List<TagOption> seedTags() {
        List<TagOption> tags = new ArrayList<>();
        int[] seq = {0};
        String[][] categories = {{"1", "外套"}, {"2", "上装"}, {"3", "裤装"}, {"4", "鞋履"}, {"5", "配饰"},
                {"6", "裙装"}, {"7", "连体装"}, {"8", "套装与专用服装"}, {"9", "家居服"}, {"10", "其他"}};
        for (String[] c : categories) {
            tags.add(tag(1, null, c[1], Integer.parseInt(c[0])));
        }
        addSubs(tags, 1, seq, "羽绒服", "棉服", "保暖外套", "呢大衣", "风衣", "西装外套", "夹克", "牛仔外套", "皮衣",
                "棒球服", "飞行夹克", "冲锋衣", "防晒衣", "抓绒外套", "马甲", "羽绒马甲", "运动外套", "雨衣");
        addSubs(tags, 2, seq, "T恤", "Polo衫", "衬衣", "毛衣", "针织衫", "针织开衫", "卫衣", "连帽卫衣", "背心",
                "吊带衫", "打底衫", "雪纺衫");
        addSubs(tags, 3, seq, "牛仔裤", "运动裤", "卫裤", "休闲裤", "西裤", "工装裤", "束脚裤", "阔腿裤", "打底裤",
                "瑜伽裤", "骑行裤", "短裤", "牛仔短裤", "运动短裤", "西装短裤", "背带裤");
        addSubs(tags, 4, seq, "运动鞋", "跑鞋", "帆布鞋", "板鞋", "皮鞋", "乐福鞋", "高跟鞋", "平底鞋", "凉鞋",
                "拖鞋", "短靴", "长靴", "雪地靴");
        addSubs(tags, 5, seq, "围巾", "丝巾", "帽子", "手套", "袜子", "领带", "腰带");
        addSubs(tags, 6, seq, "半身裙", "百褶裙", "牛仔裙", "A字裙", "长裙", "短裙");
        addSubs(tags, 7, seq, "连衣裙", "针织连衣裙", "衬衣裙", "吊带连衣裙", "背带裙", "连体裤", "连体短裤");
        addSubs(tags, 8, seq, "西装套装", "运动套装", "休闲套装", "旗袍", "汉服", "礼服");
        addSubs(tags, 9, seq, "保暖内衣", "秋衣", "秋裤", "睡衣", "家居服");
        addSubs(tags, 10, seq, "其他");
        int colorId = 31;
        for (String c : new String[]{"黑色", "白色", "米色", "浅米色", "灰色", "蓝色", "浅蓝", "藏青", "绿色",
                "薄荷绿", "红色", "粉色", "黄色", "棕色", "卡其色", "紫色", "橙色", "花色"}) {
            tags.add(tag(3, null, c, colorId++));
        }
        int seasonId = 61;
        for (String s : new String[]{"春", "夏", "秋", "冬"}) {
            tags.add(tag(4, null, s, seasonId++));
        }
        return tags;
    }

    private static void addSubs(List<TagOption> tags, int parentId, int[] seq, String... names) {
        for (String n : names) {
            tags.add(tag(2, parentId, n, 100 + (++seq[0])));
        }
    }

    private static TagOption tag(int dimension, Integer parentId, String value, int tagId) {
        TagOption t = new TagOption();
        t.setTagId(tagId);
        t.setDimension(dimension);
        t.setParentId(parentId);
        t.setValue(value);
        return t;
    }
}
