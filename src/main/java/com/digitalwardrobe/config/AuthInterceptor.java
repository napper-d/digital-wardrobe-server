package com.digitalwardrobe.config;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.digitalwardrobe.common.BizException;
import com.digitalwardrobe.common.ErrorCode;
import com.digitalwardrobe.common.UserContextHolder;
import com.digitalwardrobe.entity.Session;
import com.digitalwardrobe.entity.User;
import com.digitalwardrobe.mapper.SessionMapper;
import com.digitalwardrobe.mapper.UserMapper;
import com.digitalwardrobe.storage.LocalObjectStorage;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * 安全中间件：校验 Authorization: Bearer <token>，解析会话与用户身份；登录接口除外。
 */
@Component
public class AuthInterceptor implements HandlerInterceptor {
    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");

    private final SessionMapper sessionMapper;
    private final UserMapper userMapper;

    public AuthInterceptor(SessionMapper sessionMapper, UserMapper userMapper) {
        this.sessionMapper = sessionMapper;
        this.userMapper = userMapper;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
            return true;
        }
        String header = request.getHeader("Authorization");
        if (header == null || header.isBlank()) {
            throw new BizException(ErrorCode.NOT_LOGIN, ErrorCode.NOT_LOGIN_MSG);
        }
        String token = header.trim();
        if (token.regionMatches(true, 0, "Bearer ", 0, 7)) {
            token = token.substring(7).trim();
        }
        if (token.isEmpty()) {
            throw new BizException(ErrorCode.NOT_LOGIN, ErrorCode.NOT_LOGIN_MSG);
        }
        String hash = LocalObjectStorage.sha256Hex(token);
        Session session = sessionMapper.selectOne(Wrappers.<Session>lambdaQuery().eq(Session::getTokenHash, hash));
        if (session == null || session.getStatus() == null || session.getStatus() != 1) {
            throw new BizException(ErrorCode.SESSION_EXPIRED, ErrorCode.SESSION_EXPIRED_MSG);
        }
        LocalDateTime now = LocalDateTime.now();
        if (session.getExpireAt() == null || session.getExpireAt().isBefore(now)) {
            session.setStatus(2);
            sessionMapper.updateById(session);
            throw new BizException(ErrorCode.SESSION_EXPIRED, ErrorCode.SESSION_EXPIRED_MSG);
        }
        User user = userMapper.selectById(session.getUserId());
        if (user == null || user.getStatus() == null || user.getStatus() != 1) {
            throw new BizException(ErrorCode.SESSION_EXPIRED, ErrorCode.SESSION_EXPIRED_MSG);
        }
        if (session.getLastActiveAt() == null || session.getLastActiveAt().isBefore(now.minusSeconds(60))) {
            session.setLastActiveAt(now);
            sessionMapper.updateById(session);
        }
        UserContextHolder.set(new UserContextHolder.SessionUser(user.getUserId(), session.getSessionId(), token,
                session.getExpireAt().format(FMT)));
        return true;
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler, Exception ex) {
        UserContextHolder.clear();
    }
}
