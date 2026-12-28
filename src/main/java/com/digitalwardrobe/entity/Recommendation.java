package com.digitalwardrobe.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("recommendation")
public class Recommendation {
    @TableId(type = IdType.AUTO)
    private Integer recommendationId;
    private Integer ownerId;
    private String requestId;
    private Long snapshotId;
    private String occasion;
    private String reason;
    private LocalDateTime generatedAt;
    private LocalDateTime displayedAt;
    /** 展示前为空，此后为 已展示 / 已采用 / 已失效 */
    private String status;
    private LocalDateTime adoptedAt;
}
