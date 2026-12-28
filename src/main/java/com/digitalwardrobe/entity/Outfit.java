package com.digitalwardrobe.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("outfit")
public class Outfit {
    @TableId(type = IdType.AUTO)
    private Integer outfitId;
    private Integer userId;
    private String name;
    private Integer recommendationId;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
