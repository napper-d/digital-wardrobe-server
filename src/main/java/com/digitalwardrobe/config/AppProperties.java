package com.digitalwardrobe.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 应用配置：全部来自环境变量（见 .env.example）。
 */
@Data
@ConfigurationProperties(prefix = "app")
public class AppProperties {
    private int sessionTtlHours = 168;
    private int tempPhotoTtlHours = 24;
    private String signSecret = "digital-wardrobe-local-sign-secret-change-me";
    private int accessUrlTtlSeconds = 1800;
    private boolean devStub = false;

    private Wechat wechat = new Wechat();
    private Qweather qweather = new Qweather();
    private Dashscope dashscope = new Dashscope();
    private Storage storage = new Storage();

    @Data
    public static class Wechat {
        private String appId = "";
        private String appSecret = "";
    }

    @Data
    public static class Qweather {
        private String apiHost = "";
        private String keyId = "";
        private String devId = "";
        private String projectId = "";
        private String privateKeyPath = "secrets/qweather_ed25519_private.pem";
    }

    @Data
    public static class Dashscope {
        private String apiKey = "";
        private String baseUrl = "https://dashscope.aliyuncs.com";
        private String visionModel = "qwen-vl-max";
        private String tryonModel = "aitryon";
    }

    @Data
    public static class Storage {
        private String type = "local";
        private String localDir = "./data/photos";
        private String publicBaseUrl = "";
    }
}
