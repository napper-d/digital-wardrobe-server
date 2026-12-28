package com.digitalwardrobe.external;

/**
 * 微信登录客户端：用小程序临时凭据换取平台身份（对应 AuthProvider.exchangeCode）。
 */
public interface WeChatClient {

    WeChatIdentity exchangeCode(String tempCredential);

    record WeChatIdentity(String platformId, String unionId) {
    }
}
