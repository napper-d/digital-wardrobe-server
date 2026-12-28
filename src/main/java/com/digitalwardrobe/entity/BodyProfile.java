package com.digitalwardrobe.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("body_profile")
public class BodyProfile {
    @TableId(type = IdType.AUTO)
    private Integer profileId;
    private Integer userId;
    private Integer photoId;
    private Integer version;
    private LocalDateTime updatedAt;
}
