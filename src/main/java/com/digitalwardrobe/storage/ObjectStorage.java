package com.digitalwardrobe.storage;

/**
 * 对象存储抽象：本地目录（开发/自建）与云端对象存储（如腾讯云 COS）实现同一接口。
 * 数据库只保存对象 key，访问地址按需临时签发。
 */
public interface ObjectStorage {

    void put(String key, byte[] bytes, String contentType);

    byte[] get(String key);

    boolean exists(String key);

    void delete(String key);

    /**
     * 生成带有效期的临时访问地址（默认给小程序/外部服务访问）。
     */
    String signedUrl(String key, int ttlSeconds);

    /**
     * 外部服务可访问的公网地址；本地未配置公网前缀时返回 null。
     */
    String publicUrl(String key, int ttlSeconds);
}
