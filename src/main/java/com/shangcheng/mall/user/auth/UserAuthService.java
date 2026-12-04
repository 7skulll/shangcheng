package com.shangcheng.mall.user.auth;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.regex.Pattern;

import com.shangcheng.mall.user.api.AuthenticatedUser;
import com.shangcheng.mall.user.api.UserRole;
import com.shangcheng.mall.user.domain.MallUserEntity;
import com.shangcheng.mall.user.domain.UserAuthException;
import com.shangcheng.mall.user.mapper.MallUserMapper;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Profile({"dev", "test"})
@Service
public class UserAuthService {

    private static final Pattern USERNAME_PATTERN = Pattern.compile("^[a-zA-Z0-9_.-]{3,32}$");

    private final MallUserMapper userMapper;
    private final PasswordHasher passwordHasher;
    private final UserSessionService sessionService;

    public UserAuthService(MallUserMapper userMapper,
                           PasswordHasher passwordHasher,
                           UserSessionService sessionService) {
        this.userMapper = userMapper;
        this.passwordHasher = passwordHasher;
        this.sessionService = sessionService;
    }

    @Transactional
    public AuthResult register(String rawUsername, String rawPassword, String rawNickname) {
        String username = rawUsername == null ? "" : rawUsername.trim();
        if (!USERNAME_PATTERN.matcher(username).matches()) {
            throw new UserAuthException(
                    HttpStatus.BAD_REQUEST,
                    "INVALID_USERNAME",
                    "用户名需为 3~32 位字母、数字或 _.- 组合"
            );
        }
        if (rawPassword == null || rawPassword.length() < 6 || rawPassword.length() > 72) {
            throw new UserAuthException(
                    HttpStatus.BAD_REQUEST,
                    "INVALID_PASSWORD",
                    "密码长度需在 6~72 位之间"
            );
        }
        String nickname = (rawNickname == null || rawNickname.isBlank())
                ? username
                : rawNickname.trim();
        if (nickname.length() > 64) {
            nickname = nickname.substring(0, 64);
        }

        if (userMapper.findByUsername(username) != null) {
            throw new UserAuthException(HttpStatus.CONFLICT, "USERNAME_EXISTS", "该用户名已被注册");
        }

        LocalDateTime now = utcNow();
        MallUserEntity entity = new MallUserEntity();
        entity.setUsername(username);
        entity.setNickname(nickname);
        entity.setRole(UserRole.BUYER.name());
        entity.setStatus("ACTIVE");
        entity.setPasswordHash(passwordHasher.hash(rawPassword));
        entity.setCreatedAt(now);
        entity.setUpdatedAt(now);
        try {
            userMapper.insert(entity);
        } catch (DuplicateKeyException ex) {
            throw new UserAuthException(HttpStatus.CONFLICT, "USERNAME_EXISTS", "该用户名已被注册");
        }

        AuthenticatedUser authUser = new AuthenticatedUser(entity.getId(), entity.getUsername(), UserRole.BUYER);
        String token = sessionService.createSession(authUser, entity.getNickname());
        return new AuthResult(token, new UserProfile(entity.getId(), entity.getUsername(), entity.getNickname(), UserRole.BUYER));
    }

    public AuthResult login(String rawUsername, String rawPassword) {
        String username = rawUsername == null ? "" : rawUsername.trim();
        if (username.isEmpty() || rawPassword == null || rawPassword.isEmpty()) {
            throw UserAuthException.unauthorized("INVALID_CREDENTIALS", "请输入用户名和密码");
        }

        MallUserEntity entity = userMapper.findByUsername(username);
        if (entity == null || entity.getPasswordHash() == null
                || !passwordHasher.matches(rawPassword, entity.getPasswordHash())) {
            throw UserAuthException.unauthorized("INVALID_CREDENTIALS", "用户名或密码错误");
        }
        if (!"ACTIVE".equalsIgnoreCase(entity.getStatus())) {
            throw UserAuthException.forbidden("USER_DISABLED", "该账号已被禁用");
        }

        UserRole role = UserRole.valueOf(entity.getRole());
        String displayNickname = (entity.getNickname() == null || entity.getNickname().isBlank())
                ? entity.getUsername()
                : entity.getNickname();
        AuthenticatedUser authUser = new AuthenticatedUser(entity.getId(), entity.getUsername(), role);
        String token = sessionService.createSession(authUser, displayNickname);
        return new AuthResult(token, new UserProfile(entity.getId(), entity.getUsername(), displayNickname, role));
    }

    public UserProfile getProfile(AuthenticatedUser currentUser) {
        MallUserEntity entity = userMapper.selectById(currentUser.userId());
        String nickname = (entity != null && entity.getNickname() != null && !entity.getNickname().isBlank())
                ? entity.getNickname()
                : currentUser.username();
        return new UserProfile(currentUser.userId(), currentUser.username(), nickname, currentUser.role());
    }

    public void logout(String token) {
        sessionService.revokeSession(token);
    }

    @Transactional
    public void ensureAdminAccount(String username, String rawPassword, String nickname) {
        MallUserEntity existing = userMapper.findByUsername(username);
        LocalDateTime now = utcNow();
        if (existing == null) {
            MallUserEntity entity = new MallUserEntity();
            entity.setUsername(username);
            entity.setNickname(nickname);
            entity.setRole(UserRole.ADMIN.name());
            entity.setStatus("ACTIVE");
            entity.setPasswordHash(passwordHasher.hash(rawPassword));
            entity.setCreatedAt(now);
            entity.setUpdatedAt(now);
            userMapper.insert(entity);
        } else if (existing.getPasswordHash() == null || existing.getPasswordHash().isBlank()) {
            existing.setPasswordHash(passwordHasher.hash(rawPassword));
            if (existing.getNickname() == null || existing.getNickname().isBlank()) {
                existing.setNickname(nickname);
            }
            existing.setRole(UserRole.ADMIN.name());
            existing.setUpdatedAt(now);
            userMapper.updateById(existing);
        }
    }

    private static LocalDateTime utcNow() {
        return LocalDateTime.ofInstant(Instant.now().truncatedTo(ChronoUnit.MILLIS), ZoneOffset.UTC);
    }

    public record UserProfile(long userId, String username, String nickname, UserRole role) {
    }

    public record AuthResult(String token, UserProfile user) {
    }
}
