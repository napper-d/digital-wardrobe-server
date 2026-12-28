package com.digitalwardrobe.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.digitalwardrobe.entity.Weather;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDate;

/**
 * 天气快照（weather_snapshot）数据访问。
 */
@Mapper
public interface WeatherMapper extends BaseMapper<Weather> {

    @Select("SELECT * FROM weather_snapshot WHERE city_id = #{cityId} AND weather_date = #{weatherDate} "
            + "AND source = 'SERVICE' ORDER BY data_at DESC, snapshot_id DESC LIMIT 1")
    Weather selectReusableService(@Param("cityId") String cityId, @Param("weatherDate") LocalDate weatherDate);
}
