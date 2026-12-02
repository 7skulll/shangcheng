package com.shangcheng.mall.user.service;

import java.util.Optional;

import com.shangcheng.mall.user.api.AuthContext;
import com.shangcheng.mall.user.api.AuthenticatedUser;
import com.shangcheng.mall.user.api.UserRole;
import com.shangcheng.mall.user.domain.UserAuthException;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@Component
@Profile("!dev & !test")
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
