package com.shangcheng.mall.user.dev;

import java.util.Optional;

import com.shangcheng.mall.user.api.AuthContext;
import com.shangcheng.mall.user.api.AuthenticatedUser;
import com.shangcheng.mall.user.api.UserRole;
import com.shangcheng.mall.user.domain.UserAuthException;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@Profile({"dev", "test"})
@Component
public class DevAuthContext implements AuthContext {

    private final ThreadLocal<AuthenticatedUser> holder = new ThreadLocal<>();

    public void setCurrentUser(AuthenticatedUser user) {
        if (user == null) {
            holder.remove();
        } else {
            holder.set(user);
        }
    }

    public void clear() {
        holder.remove();
    }

    @Override
    public Optional<AuthenticatedUser> currentUser() {
        return Optional.ofNullable(holder.get());
    }

    @Override
    public AuthenticatedUser requireCurrentUser() {
        AuthenticatedUser user = holder.get();
        if (user == null) {
            throw UserAuthException.unauthorized("Authentication required");
        }
        return user;
    }

    @Override
    public long requireCurrentUserId() {
        return requireCurrentUser().userId();
    }

    @Override
    public AuthenticatedUser requireRole(UserRole requiredRole) {
        AuthenticatedUser user = requireCurrentUser();
        if (user.role() != requiredRole) {
            throw UserAuthException.forbidden("Required role: " + requiredRole);
        }
        return user;
    }
}
