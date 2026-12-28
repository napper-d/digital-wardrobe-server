package com.digitalwardrobe.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.digitalwardrobe.entity.Recommendation;
import com.digitalwardrobe.entity.RecommendationItem;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 推荐与推荐组合明细（recommendation / recommendation_item）数据访问。
 */
@Mapper
public interface RecommendationMapper extends BaseMapper<Recommendation> {

    @Select("SELECT * FROM recommendation_item WHERE recommendation_id = #{recommendationId} AND set_role = #{setRole} ORDER BY position_no ASC")
    List<RecommendationItem> selectItems(@Param("recommendationId") int recommendationId, @Param("setRole") String setRole);

    @Insert("INSERT INTO recommendation_item (recommendation_id, set_role, item_id, position_no, item_label) "
            + "VALUES (#{recommendationId}, #{setRole}, #{itemId}, #{positionNo}, #{itemLabel})")
    int insertItem(RecommendationItem item);

    @Delete("DELETE FROM recommendation_item WHERE recommendation_id = #{recommendationId} AND set_role = #{setRole}")
    int deleteItems(@Param("recommendationId") int recommendationId, @Param("setRole") String setRole);
}
