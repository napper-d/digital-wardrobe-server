package com.digitalwardrobe.external;

import java.util.List;

/**
 * 图像属性识别客户端：识别衣物品类、子类、主色、适用季节，返回字段建议与置信度。
 */
public interface RecognitionClient {

    /**
     * @param imageBytes 原图字节
     * @param contentType 图片 MIME
     * @param publicUrl 公网可访问地址（为空时使用 base64 data URL）
     * @return 识别结果；识别失败返回 recognized=false 的空建议，不抛异常
     */
    RecognitionResult recognize(byte[] imageBytes, String contentType, String publicUrl);

    record Suggestion(String fieldName, String suggestedValue, float confidence) {
    }

    record RecognitionResult(boolean recognized, List<Suggestion> suggestions) {
        public static RecognitionResult failed() {
            return new RecognitionResult(false, List.of());
        }
    }
}
