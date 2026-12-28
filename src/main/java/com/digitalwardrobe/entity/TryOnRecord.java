package com.digitalwardrobe.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("try_on_record")
public class TryOnRecord {
    @TableId(type = IdType.AUTO)
    private Integer recordId;
    private Integer userId;
    private Integer profileId;
    private Integer profileVersion;
    private Integer outfitId;
    private String requestId;
    private String externalTaskId;
    /** 待提交 / 生成中 / 状态待确认 / 待保存 / 已成功 / 已失败 / 结果拒绝 */
    private String status;
    private LocalDateTime consentedAt;
    /** JSON 文本：名称、衣物编号和名称快照 */
    private String snapshot;
    private String tempKey;
    private Integer resultPhotoId;
    private String errorCode;
    private LocalDateTime createdAt;
    private LocalDateTime completedAt;
}
