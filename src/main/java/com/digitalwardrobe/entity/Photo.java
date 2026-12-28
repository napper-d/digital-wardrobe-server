package com.digitalwardrobe.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("photo")
public class Photo {
    @TableId(type = IdType.AUTO)
    private Integer photoId;
    private Integer ownerId;
    /** 1 衣物照片 2 人体照片 3 试穿结果 */
    private Integer purpose;
    private Integer itemId;
    private String originalKey;
    private String thumbnailKey;
    /** 1 临时 2 已保存 3 待清理 */
    private Integer status;
    private LocalDateTime createdAt;
}
