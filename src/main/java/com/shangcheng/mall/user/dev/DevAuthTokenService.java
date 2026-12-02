package com.shangcheng.mall.user.dev;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import com.shangcheng.mall.user.api.AuthenticatedUser;
import com.shangcheng.mall.user.api.UserRole;
import com.shangcheng.mall.user.domain.MallUserEntity;
import com.shangcheng.mall.user.mapper.MallUserMapper;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Profile({"dev", "test"})
@Service
public class DevAuthTokenService {

    private final MallUserMapper userMapper;
    private final Map<String, AuthenticatedUser> tokens = new ConcurrentHashMap<>();

    public DevAuthTokenService(MallUserMapper userMapper) {
        this.userMapper = userMapper;
    }

    @Transactional
    public IssuedToken issueToken(String username, UserRole role) {
        if (username == null || username.isBlank()) {
            throw new IllegalArgumentException("username must not be blank");
        }
        if (role == null) {
            throw new IllegalArgumentException("role must not be null");
        }
        MallUserEntity existing = userMapper.findByUsername(username);
        LocalDateTime now = LocalDateTime.ofInstant(Instant.now().truncatedTo(ChronoUnit.MILLIS), ZoneOffset.UTC);
        if (existing == null) {
            MallUserEntity entity = new MallUserEntity();
            entity.setUsername(username);
            entity.setRole(role.name());
            entity.setStatus("ACTIVE");
            entity.setCreatedAt(now);
            entity.setUpdatedAt(now);
            userMapper.insert(entity);
            existing = entity;
        } else if (!existing.getRole().equals(role.name())) {
            existing.setRole(role.name());
            existing.setUpdatedAt(now);
            userMapper.updateById(existing);
        }
        AuthenticatedUser user = new AuthenticatedUser(existing.getId(), existing.getUsername(), role);
        String token = "dev-" + UUID.randomUUID().toString().replace("-", "");
        tokens.put(token, user);
        return new IssuedToken(token, user);
    }

    public Optional<AuthenticatedUser> resolveToken(String token) {
        if (token == null || token.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(tokens.get(token));
    }

    public void clearTokens() {
        tokens.clear();
    }

    public record IssuedToken(String token, AuthenticatedUser user) {
    }
}
