package com.digitalwardrobe.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("user_preference")
public class UserPreference {
    @TableId(type = IdType.AUTO)
    private Integer preferenceId;
    private Integer userId;
    private String defaultCityId;
    private String defaultOccasion;
    private String temperatureUnit;
    /** default 默认 / user 自设 */
    private String source;
    private LocalDateTime updatedAt;
}
