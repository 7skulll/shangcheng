package com.shangcheng.mall.user.api;

import java.util.Optional;

public interface AuthContext {

    Optional<AuthenticatedUser> currentUser();

    AuthenticatedUser requireCurrentUser();

    long requireCurrentUserId();

    AuthenticatedUser requireRole(UserRole requiredRole);
}
