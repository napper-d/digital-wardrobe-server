package com.digitalwardrobe.client;

import com.digitalwardrobe.dto.UserDtos.PreferenceVO;
import com.digitalwardrobe.dto.UserDtos.SessionVO;

/**
 * 用户与基础子系统对外客户端接口（对应详细设计 4.2.9 / 4.3.9）：
 * 供衣物管理、搭配推荐子系统读取当前会话与用户偏好。
 */
public interface UserClient {

    SessionVO getSession();

    PreferenceVO getPreference();
}
