package com.shangcheng.mall.user.api;

public record AuthenticatedUser(long userId, String username, UserRole role) {
}
