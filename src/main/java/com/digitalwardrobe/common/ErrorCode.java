package com.digitalwardrobe.common;

import java.util.Map;

/**
 * 错误码与提示文案（对应《概要设计规约》2.7）。
 */
public final class ErrorCode {
    private ErrorCode() {
    }

    public static final int SUCCESS = 1;

    // 2xxx 用户输入错误
    public static final int INPUT_INVALID = 2001;
    public static final String INPUT_INVALID_MSG = "输入有误，请检查后重试";
    public static final int SUBCATEGORY_MISMATCH = 2002;
    public static final int BATCH_LIMIT_EXCEEDED = 2003;
    public static final int BATCH_LIMIT = 50;

    // 3xxx 数据访问错误
    public static final int DATA_ERROR = 3001;
    public static final String DATA_ERROR_MSG = "数据加载失败，请稍后再试";
    public static final int VERSION_CONFLICT = 3002;
    public static final String VERSION_CONFLICT_MSG = "该衣物已在其他端修改，请刷新后重试";
    public static final int UNDO_EXPIRED = 3003;
    public static final String UNDO_EXPIRED_MSG = "已超过撤销时间";

    // 4xxx 接口调用错误
    public static final int EXTERNAL_ERROR = 4001;
    public static final String EXTERNAL_ERROR_MSG = "外部服务暂时不可用，已转为手动填写";
    public static final int UPLOAD_FAILED = 4002;
    public static final String UPLOAD_FAILED_MSG = "照片上传失败，请重试";
    public static final int WEATHER_UNAVAILABLE = 4301;
    public static final String WEATHER_UNAVAILABLE_MSG = "天气暂不可用，请重试或手动设置";
    public static final int TRYON_FAILED = 4401;
    public static final String TRYON_FAILED_MSG = "试穿生成失败，请重新试穿";
    public static final int TRYON_CONFIRMING = 4402;
    public static final String TRYON_CONFIRMING_MSG = "试穿结果确认中，请稍候查看";
    public static final int TRYON_SAVE_FAILED = 4403;
    public static final String TRYON_SAVE_FAILED_MSG = "结果保存失败，请重试保存";

    // 5xxx 权限错误
    public static final int NOT_LOGIN = 5001;
    public static final String NOT_LOGIN_MSG = "未登录，请先登录";
    public static final int SESSION_EXPIRED = 5002;
    public static final String SESSION_EXPIRED_MSG = "登录状态已失效，请重新登录";
    public static final int FORBIDDEN = 5003;
    public static final String FORBIDDEN_MSG = "无权访问该资源";

    // 6xxx 系统错误
    public static final int SYSTEM_ERROR = 6001;
    public static final String SYSTEM_ERROR_MSG = "系统发生未知错误，请稍后重试";

    public static Map<String, Object> field(String field) {
        return Map.of("field", field);
    }
}
