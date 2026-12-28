package com.digitalwardrobe.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

@Data
@TableName("wardrobe")
public class Wardrobe {
    /** 主键，与用户编号同值 */
    @TableId(type = IdType.INPUT)
    private Integer ownerId;
    /** 0/1 是否完成首次建库 */
    private Integer initialized;
    /** 0/1 本次建库是否已跳过引导 */
    private Integer guideDismissed;
    private Integer lastEntryCount;
}
