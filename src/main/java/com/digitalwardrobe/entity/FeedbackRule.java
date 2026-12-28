package com.digitalwardrobe.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("feedback_rule")
public class FeedbackRule {
    @TableId(type = IdType.AUTO)
    private Long ruleId;
    private Integer ownerId;
    private Integer recommendationId;
    /** 整套拒绝 / 单件排除 */
    private String type;
    private Integer itemId;
    private String combinationKey;
    private LocalDateTime createdAt;
    private LocalDateTime revokedAt;
}
