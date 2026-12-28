package com.digitalwardrobe.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

@Data
@TableName("auth_provider")
public class AuthProvider {
    @TableId(type = IdType.AUTO)
    private Integer providerId;
    private String providerName;
    private Boolean enabled;
    private String capabilities;
}
