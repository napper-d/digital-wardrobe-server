package com.digitalwardrobe.storage;

import com.digitalwardrobe.common.BizException;
import com.digitalwardrobe.common.ErrorCode;
import com.digitalwardrobe.config.AppProperties;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;

/**
 * 本地目录对象存储：文件落在 STORAGE_LOCAL_DIR 下，访问地址由 /files/** 提供并校验签名与有效期。
 */
@Component
public class LocalObjectStorage implements ObjectStorage {
    private static final Logger log = LoggerFactory.getLogger(LocalObjectStorage.class);

    private final AppProperties props;
    private final Path root;

    public LocalObjectStorage(AppProperties props) {
        this.props = props;
        this.root = Paths.get(props.getStorage().getLocalDir()).toAbsolutePath().normalize();
        try {
            Files.createDirectories(root);
        } catch (Exception e) {
            log.warn("无法创建本地存储目录 {}: {}", root, e.getMessage());
        }
        log.info("对象存储使用本地目录: {}", root);
    }

    private Path resolve(String key) {
        Path p = root.resolve(key).normalize();
        if (!p.startsWith(root)) {
            throw new BizException(ErrorCode.INPUT_INVALID, "非法的文件路径");
        }
        return p;
    }

    @Override
    public void put(String key, byte[] bytes, String contentType) {
        try {
            Path p = resolve(key);
            Files.createDirectories(p.getParent());
            Files.write(p, bytes);
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            log.error("写入本地对象失败 key={}", key, e);
            throw new BizException(ErrorCode.EXTERNAL_ERROR, ErrorCode.UPLOAD_FAILED_MSG);
        }
    }

    @Override
    public byte[] get(String key) {
        try {
            Path p = resolve(key);
            if (!Files.exists(p)) {
                return null;
            }
            return Files.readAllBytes(p);
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            log.error("读取本地对象失败 key={}", key, e);
            return null;
        }
    }

    @Override
    public boolean exists(String key) {
        try {
            return Files.exists(resolve(key));
        } catch (Exception e) {
            return false;
        }
    }

    @Override
    public void delete(String key) {
        try {
            Files.deleteIfExists(resolve(key));
        } catch (Exception e) {
            log.warn("删除本地对象失败 key={}: {}", key, e.getMessage());
        }
    }

    @Override
    public String signedUrl(String key, int ttlSeconds) {
        if (key == null || key.isBlank()) {
            return null;
        }
        long expires = Instant.now().getEpochSecond() + ttlSeconds;
        String sign = sign(key, expires);
        String base = baseUrl();
        return base + "/files/" + encodePath(key) + "?expires=" + expires + "&sign=" + sign;
    }

    @Override
    public String publicUrl(String key, int ttlSeconds) {
        String publicBase = props.getStorage().getPublicBaseUrl();
        if (publicBase == null || publicBase.isBlank()) {
            return null;
        }
        long expires = Instant.now().getEpochSecond() + ttlSeconds;
        String sign = sign(key, expires);
        String base = publicBase.endsWith("/") ? publicBase.substring(0, publicBase.length() - 1) : publicBase;
        return base + "/files/" + encodePath(key) + "?expires=" + expires + "&sign=" + sign;
    }

    private String baseUrl() {
        String publicBase = props.getStorage().getPublicBaseUrl();
        if (publicBase != null && !publicBase.isBlank()) {
            return publicBase.endsWith("/") ? publicBase.substring(0, publicBase.length() - 1) : publicBase;
        }
        try {
            ServletRequestAttributes attrs = (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
            if (attrs != null) {
                HttpServletRequest req = attrs.getRequest();
                String scheme = req.getHeader("X-Forwarded-Proto");
                if (scheme == null || scheme.isBlank()) {
                    scheme = req.getScheme();
                }
                String host = req.getHeader("X-Forwarded-Host");
                if (host == null || host.isBlank()) {
                    host = req.getHeader("Host");
                }
                if (host != null && !host.isBlank()) {
                    return scheme + "://" + host;
                }
            }
        } catch (Exception ignored) {
            // 非请求线程（如定时/启动）时回退到本地默认地址
        }
        return "http://localhost:" + System.getProperty("server.port", "8080");
    }

    private static String encodePath(String key) {
        StringBuilder sb = new StringBuilder();
        for (String seg : key.split("/")) {
            if (seg.isEmpty()) {
                continue;
            }
            if (!sb.isEmpty()) {
                sb.append('/');
            }
            sb.append(URLEncoder.encode(seg, StandardCharsets.UTF_8).replace("+", "%20"));
        }
        return sb.toString();
    }

    public String sign(String key, long expires) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(props.getSignSecret().getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] raw = mac.doFinal((key + "|" + expires).getBytes(StandardCharsets.UTF_8));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
        } catch (Exception e) {
            throw new IllegalStateException("签名失败", e);
        }
    }

    public boolean verify(String key, String expires, String sign) {
        try {
            long exp = Long.parseLong(expires);
            if (exp < Instant.now().getEpochSecond()) {
                return false;
            }
            String expected = sign(key, exp);
            return MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8), sign.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            return false;
        }
    }

    public static String sha256Hex(String text) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
