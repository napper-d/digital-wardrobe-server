package com.digitalwardrobe.external;

import com.digitalwardrobe.common.BizException;
import com.digitalwardrobe.common.ErrorCode;
import com.digitalwardrobe.common.JsonUtil;
import com.digitalwardrobe.config.AppProperties;
import com.digitalwardrobe.storage.LocalObjectStorage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.Map;

/**
 * 微信小程序登录：调用 jscode2session 用临时凭据换取 openid。
 * 开发联调（app.dev-stub=true）时返回由 code 派生的本地模拟 openid，不访问微信服务器。
 */
@Component
public class WeChatApiClient implements WeChatClient {
    private static final Logger log = LoggerFactory.getLogger(WeChatApiClient.class);
    private static final String JSCODE2SESSION = "https://api.weixin.qq.com/sns/jscode2session";

    private final AppProperties props;
    private final RestClient restClient;

    public WeChatApiClient(AppProperties props) {
        this.props = props;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(5));
        factory.setReadTimeout(Duration.ofSeconds(8));
        this.restClient = RestClient.builder().requestFactory(factory).build();
    }

    @Override
    public WeChatIdentity exchangeCode(String tempCredential) {
        if (tempCredential == null || tempCredential.isBlank()) {
            throw BizException.input("tempCredential", "登录凭据不能为空");
        }
        if (props.isDevStub()) {
            String fake = "dev_" + LocalObjectStorage.sha256Hex(tempCredential).substring(0, 24);
            log.info("[dev-stub] 微信登录换取平台身份 code={} -> {}", tempCredential, fake);
            return new WeChatIdentity(fake, null);
        }
        String appId = props.getWechat().getAppId();
        String secret = props.getWechat().getAppSecret();
        if (appId == null || appId.isBlank() || secret == null || secret.isBlank()) {
            log.error("微信登录未配置 WECHAT_APP_ID / WECHAT_APP_SECRET");
            throw new BizException(ErrorCode.EXTERNAL_ERROR, "微信登录暂不可用，请稍后重试");
        }
        try {
            String body = restClient.get()
                    .uri(JSCODE2SESSION + "?appid={appid}&secret={secret}&js_code={code}&grant_type=authorization_code",
                            appId, secret, tempCredential)
                    .retrieve()
                    .body(String.class);
            Map<String, Object> json = JsonUtil.fromJson(body == null ? "{}" : body,
                    new com.fasterxml.jackson.core.type.TypeReference<Map<String, Object>>() {
                    });
            Object errcode = json.get("errcode");
            if (errcode != null && !"0".equals(String.valueOf(errcode))) {
                log.warn("jscode2session 失败 errcode={} errmsg={}", errcode, json.get("errmsg"));
                String hint = "40029".equals(String.valueOf(errcode)) ? "登录凭据无效或已过期，请重新登录" : "微信登录失败，请稍后重试";
                throw new BizException(ErrorCode.EXTERNAL_ERROR, hint);
            }
            String openid = json.get("openid") == null ? null : String.valueOf(json.get("openid"));
            if (openid == null || openid.isBlank()) {
                throw new BizException(ErrorCode.EXTERNAL_ERROR, "微信登录失败，请稍后重试");
            }
            String unionId = json.get("unionid") == null ? null : String.valueOf(json.get("unionid"));
            return new WeChatIdentity(openid, unionId);
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            log.error("调用 jscode2session 异常", e);
            throw new BizException(ErrorCode.EXTERNAL_ERROR, "微信登录暂不可用，请稍后重试");
        }
    }
}
