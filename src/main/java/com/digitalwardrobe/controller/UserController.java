package com.digitalwardrobe.controller;

import com.digitalwardrobe.common.Result;
import com.digitalwardrobe.dto.UserDtos.CityVO;
import com.digitalwardrobe.dto.UserDtos.HomeVO;
import com.digitalwardrobe.dto.UserDtos.LoginRequest;
import com.digitalwardrobe.dto.UserDtos.LoginVO;
import com.digitalwardrobe.dto.UserDtos.LogoutVO;
import com.digitalwardrobe.dto.UserDtos.PreferenceRequest;
import com.digitalwardrobe.dto.UserDtos.PreferenceVO;
import com.digitalwardrobe.dto.UserDtos.ProfileRequest;
import com.digitalwardrobe.dto.UserDtos.ProfileVO;
import com.digitalwardrobe.dto.UserDtos.ResetRequest;
import com.digitalwardrobe.dto.UserDtos.ResolveRequest;
import com.digitalwardrobe.dto.UserDtos.SessionVO;
import com.digitalwardrobe.service.UserService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 用户与基础子系统入口（对应详细设计 4.1 UserController 的 11 个前后端接口）。
 */
@RestController
@RequestMapping("/user")
public class UserController {

    private final UserService userService;

    public UserController(UserService userService) {
        this.userService = userService;
    }

    /** （1）登录 */
    @PostMapping("/login")
    public Result<LoginVO> login(@RequestBody(required = false) LoginRequest request) {
        LoginRequest req = request == null ? new LoginRequest(null, null) : request;
        return Result.ok(userService.login(req.providerId(), req.tempCredential()));
    }

    /** （2）退出登录 */
    @PostMapping("/logout")
    public Result<LogoutVO> logout(@RequestBody(required = false) Object ignored) {
        return Result.ok(new LogoutVO(userService.logout()));
    }

    /** （3）会话校验 */
    @GetMapping("/session")
    public Result<SessionVO> getSession() {
        return Result.ok(userService.getSession());
    }

    /** （4）首页摘要 */
    @GetMapping("/home")
    public Result<HomeVO> getHomeSummary() {
        return Result.ok(userService.getHomeSummary());
    }

    /** （5）获取个人信息 */
    @GetMapping("/profile")
    public Result<ProfileVO> getProfile() {
        return Result.ok(userService.getProfile());
    }

    /** （6）修改个人信息 */
    @PostMapping("/profile/update")
    public Result<ProfileVO> updateProfile(@RequestBody ProfileRequest request) {
        return Result.ok(userService.updateProfile(request));
    }

    /** （7）获取偏好 */
    @GetMapping("/preference")
    public Result<PreferenceVO> getPreference() {
        return Result.ok(userService.getPreference());
    }

    /** （8）修改偏好 */
    @PostMapping("/preference/update")
    public Result<PreferenceVO> updatePreference(@RequestBody PreferenceRequest request) {
        return Result.ok(userService.updatePreference(request));
    }

    /** （9）恢复默认设置 */
    @PostMapping("/preference/reset")
    public Result<PreferenceVO> resetPreference(@RequestBody(required = false) ResetRequest request) {
        return Result.ok(userService.resetPreference(request == null ? null : request.confirmed()));
    }

    /** （10）城市检索 */
    @GetMapping("/city/search")
    public Result<List<CityVO>> searchCity(@RequestParam(value = "keyword", required = false) String keyword) {
        return Result.ok(userService.searchCity(keyword));
    }

    /** （11）坐标解析 */
    @PostMapping("/city/resolve")
    public Result<CityVO> resolveCity(@RequestBody ResolveRequest request) {
        return Result.ok(userService.resolveCity(request == null ? null : request.latitude(),
                request == null ? null : request.longitude()));
    }
}
