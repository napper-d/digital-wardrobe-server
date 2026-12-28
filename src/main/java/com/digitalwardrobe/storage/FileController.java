package com.digitalwardrobe.storage;

import com.digitalwardrobe.common.Result;
import com.digitalwardrobe.common.ErrorCode;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UriUtils;

import java.nio.charset.StandardCharsets;

/**
 * 本地对象存储的临时签名访问入口（GET /files/**）。
 */
@RestController
public class FileController {

    private final LocalObjectStorage storage;

    public FileController(LocalObjectStorage storage) {
        this.storage = storage;
    }

    @GetMapping("/files/**")
    public ResponseEntity<?> serve(org.springframework.web.context.request.WebRequest request,
                                   @RequestParam("expires") String expires,
                                   @RequestParam("sign") String sign) {
        String path = ((org.springframework.web.context.request.ServletWebRequest) request).getRequest().getRequestURI();
        String prefix = "/files/";
        int idx = path.indexOf(prefix);
        String rawKey = idx >= 0 ? path.substring(idx + prefix.length()) : "";
        String key = UriUtils.decode(rawKey, StandardCharsets.UTF_8);
        if (key.isBlank() || !storage.verify(key, expires, sign)) {
            return ResponseEntity.status(403).contentType(MediaType.APPLICATION_JSON)
                    .body(Result.fail(ErrorCode.FORBIDDEN, "访问地址无效或已过期", null));
        }
        byte[] bytes = storage.get(key);
        if (bytes == null) {
            return ResponseEntity.status(404).contentType(MediaType.APPLICATION_JSON)
                    .body(Result.fail(ErrorCode.DATA_ERROR, "文件不存在", null));
        }
        return ResponseEntity.ok()
                .contentType(mediaTypeOf(key))
                .cacheControl(CacheControl.noStore())
                .body(bytes);
    }

    public static MediaType mediaTypeOf(String key) {
        String k = key.toLowerCase();
        if (k.endsWith(".png")) {
            return MediaType.IMAGE_PNG;
        }
        if (k.endsWith(".webp")) {
            return MediaType.parseMediaType("image/webp");
        }
        if (k.endsWith(".gif")) {
            return MediaType.IMAGE_GIF;
        }
        return MediaType.IMAGE_JPEG;
    }
}
