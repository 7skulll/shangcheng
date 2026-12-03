package com.shangcheng.mall.security.service;

import com.shangcheng.mall.security.jwt.TokenClaims;
import com.shangcheng.mall.security.mapper.UserIdentityLinkMapper;
import com.shangcheng.mall.user.api.AuthenticatedUser;
import com.shangcheng.mall.user.api.UserRole;
import com.shangcheng.mall.user.domain.MallUserEntity;
import com.shangcheng.mall.user.domain.UserAuthException;
import com.shangcheng.mall.user.mapper.MallUserMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * 把外部身份（issuer + sub）解析为商城用户。
 *
 * <p>授权判定只使用库中的角色，令牌里的角色声明仅用于发现权限漂移并记录告警，
 * 避免身份服务配置错误时直接获得后台权限。首次登录要求令牌携带商城用户主键声明，
 * 绑定关系写入 user_identity_link，之后仅凭 subject 即可解析。
 */
@Service
public class IdentityLinkService {

    private static final Logger log = LoggerFactory.getLogger(IdentityLinkService.class);

    private final MallUserMapper userMapper;
    private final UserIdentityLinkMapper linkMapper;
    private final IdentityBindingService bindingService;

    public IdentityLinkService(MallUserMapper userMapper,
                               UserIdentityLinkMapper linkMapper,
                               IdentityBindingService bindingService) {
        this.userMapper = userMapper;
        this.linkMapper = linkMapper;
        this.bindingService = bindingService;
    }

    public AuthenticatedUser resolve(TokenClaims claims) {
        Long linkedUserId = linkMapper.findUserId(claims.issuer(), claims.subject());
        if (linkedUserId == null) {
            linkedUserId = bindingService.bind(claims);
        }
        MallUserEntity user = userMapper.selectById(linkedUserId);
        if (user == null) {
            throw UserAuthException.unauthorized("IDENTITY_USER_MISSING", "Linked mall user no longer exists");
        }
        if (!"ACTIVE".equalsIgnoreCase(user.getStatus())) {
            throw UserAuthException.forbidden("USER_DISABLED", "Mall user is not active");
        }

        UserRole role = parseRole(user);
        if (claims.roleClaim() != null && !claims.roleClaim().equalsIgnoreCase(role.name())) {
            log.warn("Token role claim does not match mall role: userId={}, claim={}, mall={}",
                    user.getId(), claims.roleClaim(), role.name());
        }
        return new AuthenticatedUser(user.getId(), user.getUsername(), role);
    }

    private static UserRole parseRole(MallUserEntity user) {
        if (user.getRole() == null) {
            throw UserAuthException.forbidden("ROLE_UNKNOWN", "Mall user has no known role");
        }
        try {
            return UserRole.valueOf(user.getRole());
        } catch (IllegalArgumentException ex) {
            throw UserAuthException.forbidden("ROLE_UNKNOWN", "Mall user has no known role");
        }
    }
}
