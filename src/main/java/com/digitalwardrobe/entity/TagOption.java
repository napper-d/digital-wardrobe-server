package com.digitalwardrobe.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

@Data
@TableName("tag_option")
public class TagOption {
    @TableId(type = IdType.AUTO)
    private Integer tagId;
    /** 1 品类 2 子类 3 颜色 4 季节 */
    private Integer dimension;
    private Integer parentId;
    private String value;
}
