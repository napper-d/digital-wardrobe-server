package com.digitalwardrobe.external;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 和风天气客户端：JWT（EdDSA）认证，查询逐日天气与城市检索。
 */
public interface QWeatherClient {

    /**
     * 查询城市当天天气；失败抛出 BizException（4301）。
     */
    DailyWeather fetchDaily(String cityId, String cityName);

    /**
     * 城市检索 / 坐标解析（location 可为关键词或 "经度,纬度"）；未配置或失败返回空列表。
     */
    List<CityInfo> lookupCity(String location);

    record DailyWeather(String cityId, LocalDate weatherDate, BigDecimal minTempC, String phenomenon,
                        LocalDateTime dataAt, List<String> attributions) {
    }

    record CityInfo(String cityId, String name, String adm1, String country) {
    }
}
