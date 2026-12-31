package com.digitalwardrobe.storage;

import com.digitalwardrobe.common.BizException;
import com.digitalwardrobe.common.ErrorCode;
import com.digitalwardrobe.config.AppProperties;
import com.qcloud.cos.COSClient;
import com.qcloud.cos.ClientConfig;
import com.qcloud.cos.auth.BasicCOSCredentials;
import com.qcloud.cos.auth.COSCredentials;
import com.qcloud.cos.http.HttpMethodName;
import com.qcloud.cos.model.COSObject;
import com.qcloud.cos.model.GeneratePresignedUrlRequest;
import com.qcloud.cos.model.ObjectMetadata;
import com.qcloud.cos.model.PutObjectRequest;
import com.qcloud.cos.region.Region;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.net.URL;
import java.util.Date;

/**
 * 腾讯云 COS 对象存储实现：数据库只保存对象 key，访问地址按需临时签名。
 * 通过 STORAGE_TYPE=cos 启用；本地开发仍使用 LocalObjectStorage。
 */
@Component
@Primary
@ConditionalOnProperty(prefix = "app.storage", name = "type", havingValue = "cos")
public class CosObjectStorage implements ObjectStorage {
    private static final Logger log = LoggerFactory.getLogger(CosObjectStorage.class);
    private static final int MAX_SIGNED_URL_TTL_SECONDS = 600;

    private final COSClient cosClient;
    private final String bucket;

    public CosObjectStorage(AppProperties props) {
        AppProperties.Storage cfg = props.getStorage();
        require(cfg.getCosSecretId(), "STORAGE_COS_SECRET_ID");
        require(cfg.getCosSecretKey(), "STORAGE_COS_SECRET_KEY");
        require(cfg.getCosRegion(), "STORAGE_COS_REGION");
        require(cfg.getCosBucket(), "STORAGE_COS_BUCKET");
        this.bucket = cfg.getCosBucket().trim();
        COSCredentials credentials = new BasicCOSCredentials(cfg.getCosSecretId().trim(), cfg.getCosSecretKey().trim());
        ClientConfig clientConfig = new ClientConfig(new Region(cfg.getCosRegion().trim()));
        this.cosClient = new COSClient(credentials, clientConfig);
        log.info("对象存储使用腾讯云 COS bucket={} region={}", bucket, cfg.getCosRegion());
    }

    private static void require(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("STORAGE_TYPE=cos 时必须配置 " + name);
        }
    }

    @Override
    public void put(String key, byte[] bytes, String contentType) {
        try {
            ObjectMetadata metadata = new ObjectMetadata();
            metadata.setContentLength(bytes.length);
            if (contentType != null && !contentType.isBlank()) {
                metadata.setContentType(contentType);
            }
            PutObjectRequest request = new PutObjectRequest(bucket, key, new ByteArrayInputStream(bytes), metadata);
            cosClient.putObject(request);
        } catch (Exception e) {
            log.error("写入 COS 对象失败 key={}", key, e);
            throw new BizException(ErrorCode.EXTERNAL_ERROR, ErrorCode.UPLOAD_FAILED_MSG);
        }
    }

    @Override
    public byte[] get(String key) {
        try {
            COSObject object = cosClient.getObject(bucket, key);
            try (InputStream in = object.getObjectContent()) {
                return in.readAllBytes();
            }
        } catch (Exception e) {
            log.warn("读取 COS 对象失败 key={}: {}", key, e.getMessage());
            return null;
        }
    }

    @Override
    public boolean exists(String key) {
        try {
            return cosClient.doesObjectExist(bucket, key);
        } catch (Exception e) {
            log.warn("检查 COS 对象失败 key={}: {}", key, e.getMessage());
            return false;
        }
    }

    @Override
    public void delete(String key) {
        try {
            cosClient.deleteObject(bucket, key);
        } catch (Exception e) {
            log.warn("删除 COS 对象失败 key={}: {}", key, e.getMessage());
        }
    }

    @Override
    public String signedUrl(String key, int ttlSeconds) {
        if (key == null || key.isBlank()) {
            return null;
        }
        int ttl = Math.max(1, Math.min(ttlSeconds, MAX_SIGNED_URL_TTL_SECONDS));
        try {
            GeneratePresignedUrlRequest request = new GeneratePresignedUrlRequest(bucket, key, HttpMethodName.GET);
            request.setExpiration(new Date(System.currentTimeMillis() + ttl * 1000L));
            URL url = cosClient.generatePresignedUrl(request);
            return url.toString();
        } catch (Exception e) {
            log.error("生成 COS 临时访问地址失败 key={}", key, e);
            return null;
        }
    }

    @Override
    public String publicUrl(String key, int ttlSeconds) {
        // COS 桶保持私有读写，外部识别/试穿服务也使用临时签名地址访问。
        return signedUrl(key, ttlSeconds);
    }

    @PreDestroy
    public void shutdown() {
        cosClient.shutdown();
    }
}
