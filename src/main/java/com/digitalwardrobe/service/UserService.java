package com.digitalwardrobe.service;

import com.digitalwardrobe.dto.UserDtos.CityVO;
import com.digitalwardrobe.dto.UserDtos.HomeVO;
import com.digitalwardrobe.dto.UserDtos.LoginVO;
import com.digitalwardrobe.dto.UserDtos.PreferenceRequest;
import com.digitalwardrobe.dto.UserDtos.PreferenceVO;
import com.digitalwardrobe.dto.UserDtos.ProfileRequest;
import com.digitalwardrobe.dto.UserDtos.ProfileVO;
import com.digitalwardrobe.dto.UserDtos.SessionVO;

import java.util.List;

/**
 * 用户与基础子系统业务接口（对应详细设计 4.1 UserServiceImpl 的 11 个方法）。
 */
public interface UserService {

    LoginVO login(Integer providerId, String tempCredential);

    boolean logout();

    SessionVO getSession();

    HomeVO getHomeSummary();

    ProfileVO getProfile();

    ProfileVO updateProfile(ProfileRequest request);

    PreferenceVO getPreference();

    PreferenceVO updatePreference(PreferenceRequest request);

    PreferenceVO resetPreference(Boolean confirmed);

    List<CityVO> searchCity(String keyword);

    CityVO resolveCity(Double latitude, Double longitude);
}
