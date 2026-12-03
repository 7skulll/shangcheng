package com.shangcheng.mall.security.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

import com.shangcheng.mall.security.jwt.TokenClaims;
import com.shangcheng.mall.security.mapper.UserIdentityLinkMapper;
import com.shangcheng.mall.user.domain.MallUserEntity;
import com.shangcheng.mall.user.domain.UserAuthException;
import com.shangcheng.mall.user.mapper.MallUserMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** 首次登录绑定外部身份与商城用户，独立事务提交，不受业务请求回滚影响。 */
@Service
public class IdentityBindingService {

    private static final Logger log = LoggerFactory.getLogger(IdentityBindingService.class);

    private final MallUserMapper userMapper;
    private final UserIdentityLinkMapper linkMapper;
    private final Clock clock;

    public IdentityBindingService(MallUserMapper userMapper, UserIdentityLinkMapper linkMapper, Clock clock) {
        this.userMapper = userMapper;
        this.linkMapper = linkMapper;
        this.clock = clock;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public long bind(TokenClaims claims) {
        Long userIdClaim = claims.userIdClaim();
        if (userIdClaim == null) {
            throw UserAuthException.unauthorized("IDENTITY_NOT_LINKED",
                    "Identity is not linked to a mall user");
        }
        MallUserEntity user = userMapper.selectById(userIdClaim);
        if (user == null) {
            throw UserAuthException.unauthorized("IDENTITY_NOT_LINKED",
                    "Identity is not linked to a mall user");
        }
        try {
            linkMapper.insert(claims.issuer(), claims.subject(), user.getId(),
                    LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC));
        } catch (DuplicateKeyException ex) {
            Long raced = linkMapper.findUserId(claims.issuer(), claims.subject());
            if (raced == null) {
                throw UserAuthException.unauthorized("IDENTITY_LINK_CONFLICT",
                        "Mall user is already linked to another external identity");
            }
            return raced;
        }
        log.info("Bound external identity to mall user: issuer={}, userId={}", claims.issuer(), user.getId());
        return user.getId();
    }
}
