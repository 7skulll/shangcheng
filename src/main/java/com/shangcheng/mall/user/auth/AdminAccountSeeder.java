package com.shangcheng.mall.user.auth;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@Profile("dev")
@Component
public class AdminAccountSeeder implements ApplicationRunner {

    private final UserAuthService authService;
    private final String adminUsername;
    private final String adminPassword;

    public AdminAccountSeeder(
            UserAuthService authService,
            @Value("${mall.auth.init-admin-username:admin}") String adminUsername,
            @Value("${mall.auth.init-admin-password:admin123456}") String adminPassword) {
        this.authService = authService;
        this.adminUsername = adminUsername;
        this.adminPassword = adminPassword;
    }

    @Override
    public void run(ApplicationArguments args) {
        authService.ensureAdminAccount(adminUsername, adminPassword, "系统管理员");
    }
}
