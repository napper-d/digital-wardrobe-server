package com.digitalwardrobe.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

@Data
@TableName("recognition_suggestion")
public class RecognitionSuggestion {
    @TableId(type = IdType.AUTO)
    private Integer suggestionId;
    private String requestId;
    private Integer photoId;
    private Integer itemId;
    /** 1 品类 2 子类 3 颜色 4 季节 */
    private Integer fieldName;
    private String suggestedValue;
    private Float confidence;
    /** 0/1 是否识别成功 */
    private Integer recognized;
    /** 1 待确认 2 已采纳 3 已修改 4 未采纳 */
    private Integer status;
}
