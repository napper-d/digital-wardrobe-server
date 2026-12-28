package com.digitalwardrobe.client;

import com.digitalwardrobe.dto.UserDtos.PreferenceVO;
import com.digitalwardrobe.dto.UserDtos.SessionVO;
import com.digitalwardrobe.service.UserService;
import org.springframework.stereotype.Component;

/**
 * 单体部署下通过本地服务调用实现 UserClient（语义等同 GET /user/session、GET /user/preference）。
 */
@Component
public class UserClientImpl implements UserClient {

    private final UserService userService;

    public UserClientImpl(UserService userService) {
        this.userService = userService;
    }

    @Override
    public SessionVO getSession() {
        return userService.getSession();
    }

    @Override
    public PreferenceVO getPreference() {
        return userService.getPreference();
    }
}
