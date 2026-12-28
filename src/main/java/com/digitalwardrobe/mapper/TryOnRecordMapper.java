package com.digitalwardrobe.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.digitalwardrobe.entity.TryOnRecord;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;

/**
 * 试穿任务记录（try_on_record）数据访问；状态迁移按原状态条件更新。
 */
@Mapper
public interface TryOnRecordMapper extends BaseMapper<TryOnRecord> {

    @Update("UPDATE try_on_record SET external_task_id = #{externalTaskId}, status = #{newStatus}, error_code = #{errorCode}, "
            + "completed_at = #{completedAt} WHERE record_id = #{recordId} AND status = #{expectedStatus}")
    int transition(@Param("recordId") int recordId, @Param("expectedStatus") String expectedStatus,
                   @Param("newStatus") String newStatus, @Param("externalTaskId") String externalTaskId,
                   @Param("errorCode") String errorCode, @Param("completedAt") LocalDateTime completedAt);

    @Update("UPDATE try_on_record SET status = #{newStatus}, temp_key = #{tempKey}, error_code = #{errorCode}, "
            + "completed_at = #{completedAt} WHERE record_id = #{recordId} AND status = #{expectedStatus}")
    int transitionWithTempKey(@Param("recordId") int recordId, @Param("expectedStatus") String expectedStatus,
                              @Param("newStatus") String newStatus, @Param("tempKey") String tempKey,
                              @Param("errorCode") String errorCode, @Param("completedAt") LocalDateTime completedAt);

    @Update("UPDATE try_on_record SET status = #{newStatus}, result_photo_id = #{resultPhotoId}, temp_key = NULL, "
            + "error_code = NULL, completed_at = #{completedAt} WHERE record_id = #{recordId} AND status = #{expectedStatus}")
    int transitionWithResult(@Param("recordId") int recordId, @Param("expectedStatus") String expectedStatus,
                             @Param("newStatus") String newStatus, @Param("resultPhotoId") Integer resultPhotoId,
                             @Param("completedAt") LocalDateTime completedAt);

    /**
     * 方案 A：生成中超过 25 秒未返回，置为状态待确认（已完成或已失败等记录不受影响）。
     */
    @Update("UPDATE try_on_record SET status = '状态待确认', error_code = #{errorCode} "
            + "WHERE record_id = #{recordId} AND status = '生成中'")
    int markConfirming(@Param("recordId") int recordId, @Param("errorCode") String errorCode);

    /**
     * 方案 A：后台同步调用成功，从非终态（生成中 / 状态待确认）进入待保存；终态记录不被覆盖。
     */
    @Update("UPDATE try_on_record SET status = '待保存', temp_key = NULL, error_code = NULL, completed_at = NULL "
            + "WHERE record_id = #{recordId} AND status IN ('生成中', '状态待确认')")
    int markWaitSaveFromActive(@Param("recordId") int recordId);

    /**
     * 方案 A：后台调用失败或迟到失败，从非终态（生成中 / 状态待确认）进入已失败；终态记录不被覆盖。
     */
    @Update("UPDATE try_on_record SET status = '已失败', error_code = #{errorCode}, completed_at = #{completedAt} "
            + "WHERE record_id = #{recordId} AND status IN ('生成中', '状态待确认')")
    int markFailedFromActive(@Param("recordId") int recordId, @Param("errorCode") String errorCode,
                             @Param("completedAt") LocalDateTime completedAt);

    @Update("UPDATE try_on_record SET profile_id = NULL WHERE profile_id = #{profileId}")
    int clearProfileRef(@Param("profileId") int profileId);

    @Update("UPDATE try_on_record SET outfit_id = NULL WHERE outfit_id = #{outfitId}")
    int clearOutfitRef(@Param("outfitId") int outfitId);

    @Select("SELECT * FROM try_on_record WHERE user_id = #{userId} AND status = '已成功' AND result_photo_id IS NOT NULL "
            + "AND (#{cursor} IS NULL OR #{cursor} = 0 OR record_id < #{cursor}) ORDER BY record_id DESC LIMIT 21")
    java.util.List<TryOnRecord> selectHistoryPage(@Param("userId") int userId, @Param("cursor") Integer cursor);
}
