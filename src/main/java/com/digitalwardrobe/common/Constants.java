package com.digitalwardrobe.common;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 业务枚举常量（与《概要设计规约》2.6 的 tinyint 取值一致）。
 */
public final class Constants {
    private Constants() {
    }

    /** 撤销删除窗口（秒） */
    public static final int UNDO_SECONDS = 10;

    // 照片用途
    public static final int PHOTO_PURPOSE_CLOTHING = 1;
    public static final int PHOTO_PURPOSE_BODY = 2;
    public static final int PHOTO_PURPOSE_TRYON = 3;
    public static final Map<Integer, String> PHOTO_PURPOSE_NAMES = new LinkedHashMap<>();

    static {
        PHOTO_PURPOSE_NAMES.put(PHOTO_PURPOSE_CLOTHING, "衣物照片");
        PHOTO_PURPOSE_NAMES.put(PHOTO_PURPOSE_BODY, "人体照片");
        PHOTO_PURPOSE_NAMES.put(PHOTO_PURPOSE_TRYON, "试穿结果");
    }

    // 照片状态
    public static final int PHOTO_STATUS_TEMP = 1;
    public static final int PHOTO_STATUS_SAVED = 2;
    public static final int PHOTO_STATUS_CLEANING = 3;

    // 衣物状态
    public static final int ITEM_STATUS_NORMAL = 1;
    public static final int ITEM_STATUS_DELETING = 2;
    public static final int ITEM_STATUS_DELETED = 3;
    public static final Map<Integer, String> ITEM_STATUS_NAMES = Map.of(1, "正常", 2, "待删除", 3, "已删除");

    // 品类（与 02-data.sql 及《需求规约》2.3 一致：九个大类加“其他”）
    public static final String CAT_TOP = "上装";
    public static final String CAT_COAT = "外套";
    public static final String CAT_PANTS = "裤装";
    public static final String CAT_SKIRT = "裙装";
    public static final String CAT_DRESS = "连体装";
    public static final String CAT_SET = "套装与专用服装";
    public static final String CAT_LOUNGEWEAR = "家居服";
    public static final String CAT_SHOES = "鞋履";
    public static final String CAT_ACCESSORY = "配饰";
    public static final String CAT_OTHER = "其他";
    public static final java.util.List<String> ALL_CATEGORIES = java.util.List.of(
            CAT_TOP, CAT_COAT, CAT_PANTS, CAT_SKIRT, CAT_DRESS, CAT_SET, CAT_LOUNGEWEAR, CAT_SHOES,
            CAT_ACCESSORY, CAT_OTHER);
    public static final java.util.List<String> CORE_CATEGORIES = java.util.List.of(
            CAT_COAT, CAT_TOP, CAT_PANTS, CAT_SKIRT, CAT_DRESS, CAT_SHOES);
    public static final java.util.List<String> BOTTOM_CATEGORIES = java.util.List.of(CAT_PANTS, CAT_SKIRT);

    // 标签维度
    public static final int DIM_CATEGORY = 1;
    public static final int DIM_SUBCATEGORY = 2;
    public static final int DIM_COLOR = 3;
    public static final int DIM_SEASON = 4;
    public static final Map<Integer, String> DIM_NAMES = new LinkedHashMap<>();

    static {
        DIM_NAMES.put(DIM_CATEGORY, "品类");
        DIM_NAMES.put(DIM_SUBCATEGORY, "子类");
        DIM_NAMES.put(DIM_COLOR, "颜色");
        DIM_NAMES.put(DIM_SEASON, "季节");
    }

    // 季节位掩码：春1 夏2 秋4 冬8
    public static final String[] SEASON_NAMES = {"春", "夏", "秋", "冬"};
    public static final int[] SEASON_BITS = {1, 2, 4, 8};

    public static int seasonBit(String name) {
        for (int i = 0; i < SEASON_NAMES.length; i++) {
            if (SEASON_NAMES[i].equals(name)) {
                return SEASON_BITS[i];
            }
        }
        return 0;
    }

    public static java.util.List<String> seasonsOf(int mask) {
        java.util.List<String> list = new java.util.ArrayList<>();
        for (int i = 0; i < SEASON_NAMES.length; i++) {
            if ((mask & SEASON_BITS[i]) != 0) {
                list.add(SEASON_NAMES[i]);
            }
        }
        return list;
    }

    // 识别建议字段
    public static final int FIELD_CATEGORY = 1;
    public static final int FIELD_SUBCATEGORY = 2;
    public static final int FIELD_COLOR = 3;
    public static final int FIELD_SEASON = 4;
    public static final Map<Integer, String> FIELD_NAMES = new LinkedHashMap<>();

    static {
        FIELD_NAMES.put(FIELD_CATEGORY, "品类");
        FIELD_NAMES.put(FIELD_SUBCATEGORY, "子类");
        FIELD_NAMES.put(FIELD_COLOR, "颜色");
        FIELD_NAMES.put(FIELD_SEASON, "季节");
    }

    public static Integer fieldCode(String name) {
        for (Map.Entry<Integer, String> e : FIELD_NAMES.entrySet()) {
            if (e.getValue().equals(name)) {
                return e.getKey();
            }
        }
        return null;
    }

    public static Integer purposeCode(Object purpose) {
        if (purpose == null) {
            return null;
        }
        if (purpose instanceof Number n) {
            int v = n.intValue();
            return PHOTO_PURPOSE_NAMES.containsKey(v) ? v : null;
        }
        String s = String.valueOf(purpose).trim();
        for (Map.Entry<Integer, String> e : PHOTO_PURPOSE_NAMES.entrySet()) {
            if (e.getValue().equals(s)) {
                return e.getKey();
            }
        }
        try {
            int v = Integer.parseInt(s);
            return PHOTO_PURPOSE_NAMES.containsKey(v) ? v : null;
        } catch (Exception e) {
            return null;
        }
    }
}
