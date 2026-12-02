package com.shangcheng.mall.user;

import com.shangcheng.mall.user.api.AuthContext;
import com.shangcheng.mall.user.dev.DevAuthContext;
import com.shangcheng.mall.user.dev.DevAuthController;
import com.shangcheng.mall.user.dev.DevAuthFilter;
import com.shangcheng.mall.user.dev.DevAuthTokenService;
import com.shangcheng.mall.user.domain.UserAuthException;
import com.shangcheng.mall.user.service.UnauthenticatedAuthContext;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DevAuthProfileIsolationTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(
                    DevAuthContext.class,
                    DevAuthController.class,
                    DevAuthFilter.class,
                    DevAuthTokenService.class,
                    UnauthenticatedAuthContext.class);

    @Test
    void devAuthBeansAreDisabledOutsideDevAndTestProfiles() {
        contextRunner
                .withPropertyValues("spring.profiles.active=prod")
                .run(context -> {
                    assertThat(context).doesNotHaveBean(DevAuthController.class);
                    assertThat(context).doesNotHaveBean(DevAuthFilter.class);
                    assertThat(context).doesNotHaveBean(DevAuthTokenService.class);
                    assertThat(context).doesNotHaveBean(DevAuthContext.class);
                    assertThat(context).hasSingleBean(AuthContext.class);
                    AuthContext authContext = context.getBean(AuthContext.class);
                    assertThat(authContext).isInstanceOf(UnauthenticatedAuthContext.class);
                    assertThatThrownBy(authContext::requireCurrentUser)
                            .isInstanceOf(UserAuthException.class);
                });
    }
}
