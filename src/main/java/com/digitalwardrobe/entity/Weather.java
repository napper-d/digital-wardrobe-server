package com.digitalwardrobe.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 天气快照（对应 weather_snapshot 表）。
 */
@Data
@TableName("weather_snapshot")
public class Weather {
    @TableId(type = IdType.AUTO)
    private Long snapshotId;
    private String cityId;
    private LocalDate weatherDate;
    private BigDecimal minTempC;
    private String phenomenon;
    /** SERVICE / MANUAL */
    private String source;
    private LocalDateTime dataAt;
    /** JSON 数组文本 */
    private String attributions;
}
