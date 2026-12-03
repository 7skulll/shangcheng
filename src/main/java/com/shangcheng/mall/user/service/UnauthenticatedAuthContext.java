package com.shangcheng.mall.user.service;

import java.util.Optional;

import com.shangcheng.mall.user.api.AuthContext;
import com.shangcheng.mall.user.api.AuthenticatedUser;
import com.shangcheng.mall.user.api.UserRole;
import com.shangcheng.mall.user.domain.UserAuthException;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/** 未接入身份服务时的兜底上下文：不识别任何凭据，受保护接口统一 401。 */
@Component
@Profile("!dev & !test")
@ConditionalOnProperty(name = "mall.auth.mode", havingValue = "disabled", matchIfMissing = true)
public class UnauthenticatedAuthContext implements AuthContext {

    @Override
    public Optional<AuthenticatedUser> currentUser() {
        return Optional.empty();
    }

    @Override
    public AuthenticatedUser requireCurrentUser() {
        throw UserAuthException.unauthorized("Authentication required");
    }

    @Override
    public long requireCurrentUserId() {
        return requireCurrentUser().userId();
    }

    @Override
    public AuthenticatedUser requireRole(UserRole requiredRole) {
        throw UserAuthException.unauthorized("Authentication required");
    }
}
