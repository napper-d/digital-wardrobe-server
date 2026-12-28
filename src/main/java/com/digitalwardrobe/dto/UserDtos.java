package com.digitalwardrobe.dto;

import com.fasterxml.jackson.annotation.JsonSetter;

import java.time.LocalDateTime;

/**
 * 用户与基础子系统请求/响应对象。
 */
public class UserDtos {

    public record LoginRequest(Integer providerId, String tempCredential) {
    }

    public record LoginVO(Integer userId, Boolean valid, String expireAt, String token, Boolean firstLogin) {
    }

    public record LogoutVO(Boolean revoked) {
    }

    public record SessionVO(Integer userId, Boolean valid, String expireAt) {
    }

    public record HomeVO(String nickname, String defaultCityId, String defaultOccasion, String preferenceSource) {
    }

    /** 修改资料：省略的字段保持原值；显式传 null 表示清空头像 */
    public static class ProfileRequest {
        private String nickname;
        private Integer avatarPhotoId;
        private boolean nicknamePresent;
        private boolean avatarPhotoIdPresent;

        public String getNickname() {
            return nickname;
        }

        @JsonSetter("nickname")
        public void setNickname(String nickname) {
            this.nickname = nickname;
            this.nicknamePresent = true;
        }

        public Integer getAvatarPhotoId() {
            return avatarPhotoId;
        }

        @JsonSetter("avatarPhotoId")
        public void setAvatarPhotoId(Integer avatarPhotoId) {
            this.avatarPhotoId = avatarPhotoId;
            this.avatarPhotoIdPresent = true;
        }

        public boolean isNicknamePresent() {
            return nicknamePresent;
        }

        public boolean isAvatarPhotoIdPresent() {
            return avatarPhotoIdPresent;
        }
    }

    public record ProfileVO(String nickname, Integer avatarPhotoId, String avatarUrl) {
    }

    /** 修改偏好：省略的字段保持原值；城市和场合可显式传 null */
    public static class PreferenceRequest {
        private String defaultCityId;
        private String defaultOccasion;
        private String temperatureUnit;
        private boolean defaultCityIdPresent;
        private boolean defaultOccasionPresent;
        private boolean temperatureUnitPresent;

        public String getDefaultCityId() {
            return defaultCityId;
        }

        @JsonSetter("defaultCityId")
        public void setDefaultCityId(String defaultCityId) {
            this.defaultCityId = defaultCityId;
            this.defaultCityIdPresent = true;
        }

        public String getDefaultOccasion() {
            return defaultOccasion;
        }

        @JsonSetter("defaultOccasion")
        public void setDefaultOccasion(String defaultOccasion) {
            this.defaultOccasion = defaultOccasion;
            this.defaultOccasionPresent = true;
        }

        public String getTemperatureUnit() {
            return temperatureUnit;
        }

        @JsonSetter("temperatureUnit")
        public void setTemperatureUnit(String temperatureUnit) {
            this.temperatureUnit = temperatureUnit;
            this.temperatureUnitPresent = true;
        }

        public boolean isDefaultCityIdPresent() {
            return defaultCityIdPresent;
        }

        public boolean isDefaultOccasionPresent() {
            return defaultOccasionPresent;
        }

        public boolean isTemperatureUnitPresent() {
            return temperatureUnitPresent;
        }
    }

    public record PreferenceVO(String defaultCityId, String defaultOccasion, String temperatureUnit, String cityName,
                               String source) {
    }

    public record ResetRequest(Boolean confirmed) {
    }

    public record CityVO(String cityId, String name, String adm1, String country) {
    }

    public record ResolveRequest(Double latitude, Double longitude) {
    }

    public record CityListVO(java.util.List<CityVO> cities, LocalDateTime updatedAt) {
    }
}
