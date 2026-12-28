package com.digitalwardrobe.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

@Data
@TableName("clothing_item")
public class ClothingItem {
    @TableId(type = IdType.AUTO)
    private Integer itemId;
    private Integer ownerId;
    private Integer photoId;
    private Integer category;
    private Integer subcategory;
    private Integer primaryColor;
    /** 适用季节位掩码：春1 夏2 秋4 冬8 */
    private Integer seasonMask;
    /** 1 正常 2 待删除 3 已删除 */
    private Integer status;
    private LocalDateTime updatedAt;
    private LocalDateTime deletedAt;

    /** 识别请求号（仅新增时使用，不落库） */
    @TableField(exist = false)
    private String requestId;
    /** 适用季节名称（请求/响应使用，不落库） */
    @TableField(exist = false)
    private List<String> seasons;
    /** 品类/子类/主色名称（新增、修改请求使用，不落库；落库字段为标签编号） */
    @TableField(exist = false)
    private String categoryName;
    @TableField(exist = false)
    private String subcategoryName;
    @TableField(exist = false)
    private String primaryColorName;
}
