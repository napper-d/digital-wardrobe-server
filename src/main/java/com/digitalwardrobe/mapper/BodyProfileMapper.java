package com.digitalwardrobe.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.digitalwardrobe.entity.BodyProfile;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;

/**
 * 人体档案（body_profile）数据访问；换图与删除同时匹配用户编号与版本。
 */
@Mapper
public interface BodyProfileMapper extends BaseMapper<BodyProfile> {

    @Update("UPDATE body_profile SET photo_id = #{photoId}, version = version + 1, updated_at = #{updatedAt} "
            + "WHERE profile_id = #{profileId} AND user_id = #{userId} AND version = #{version}")
    int updatePhoto(@Param("profileId") int profileId, @Param("userId") int userId,
                    @Param("photoId") int photoId, @Param("version") int version,
                    @Param("updatedAt") LocalDateTime updatedAt);

    @Delete("DELETE FROM body_profile WHERE profile_id = #{profileId} AND user_id = #{userId} AND version = #{version}")
    int deleteByVersion(@Param("profileId") int profileId, @Param("userId") int userId, @Param("version") int version);
}
