package com.digitalwardrobe.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("`user`")
public class User {
    @TableId(type = IdType.AUTO)
    private Integer userId;
    private Integer providerId;
    private String platformId;
    private String nickname;
    private Integer avatarPhotoId;
    /** 1 正常 2 停用 3 待注销 */
    private Integer status;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
