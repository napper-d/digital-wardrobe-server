package com.digitalwardrobe.common;

/**
 * 当前请求的登录用户上下文（由认证拦截器写入，请求结束后清理）。
 */
public final class UserContextHolder {
    private static final ThreadLocal<SessionUser> HOLDER = new ThreadLocal<>();

    private UserContextHolder() {
    }

    public static void set(SessionUser user) {
        HOLDER.set(user);
    }

    public static SessionUser get() {
        return HOLDER.get();
    }

    public static int getUserId() {
        SessionUser u = HOLDER.get();
        return u == null ? 0 : u.userId();
    }

    public static void clear() {
        HOLDER.remove();
    }

    public record SessionUser(int userId, long sessionId, String token, String expireAt) {
    }
}
