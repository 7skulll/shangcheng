package com.shangcheng.mall.user.auth;

import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.Optional;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.shangcheng.mall.user.api.AuthenticatedUser;
import com.shangcheng.mall.user.api.UserRole;
import org.springframework.context.annotation.Profile;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

@Profile({"dev", "test"})
@Service
public class UserSessionService {

    private static final String KEY_PREFIX = "mall:auth:session:";
    private static final Duration SESSION_TTL = Duration.ofDays(7);

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;
    private final SecureRandom secureRandom = new SecureRandom();

    public UserSessionService(StringRedisTemplate redisTemplate, ObjectMapper objectMapper) {
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
    }

    public String createSession(AuthenticatedUser user, String nickname) {
        byte[] bytes = new byte[32];
        secureRandom.nextBytes(bytes);
        String token = "sc_" + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        SessionPayload payload = new SessionPayload(
                user.userId(),
                user.username(),
                user.role().name(),
                nickname
        );
        try {
            String json = objectMapper.writeValueAsString(payload);
            redisTemplate.opsForValue().set(KEY_PREFIX + token, json, SESSION_TTL);
            return token;
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to serialize session", ex);
        }
    }

    public Optional<AuthenticatedUser> resolveSession(String token) {
        if (token == null || !token.startsWith("sc_")) {
            return Optional.empty();
        }
        String json = redisTemplate.opsForValue().get(KEY_PREFIX + token);
        if (json == null || json.isBlank()) {
            return Optional.empty();
        }
        try {
            SessionPayload payload = objectMapper.readValue(json, SessionPayload.class);
            UserRole role = UserRole.valueOf(payload.role());
            return Optional.of(new AuthenticatedUser(payload.userId(), payload.username(), role));
        } catch (Exception ex) {
            return Optional.empty();
        }
    }

    public void revokeSession(String token) {
        if (token != null && token.startsWith("sc_")) {
            redisTemplate.delete(KEY_PREFIX + token);
        }
    }

    private record SessionPayload(long userId, String username, String role, String nickname) {
    }
}
