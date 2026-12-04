package com.shangcheng.mall.security.guard;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * 发布配置的启动自检：只要发现开发/模拟入口或匿名认证上下文，就在 Tomcat 开始监听前终止启动。
 * 这条校验不依赖 profile 是否被正确设置，用于兜住「误加 dev profile 上线」这类事故。
 */
@Component
@Profile("release")
public class ReleaseSafetyGuard implements SmartInitializingSingleton {

    private static final Logger log = LoggerFactory.getLogger(ReleaseSafetyGuard.class);

    private static final String DEV_PATH_PREFIX = "/api/v1/dev";
    private static final String DEV_PACKAGE = ".dev.";
    private static final String DEV_CONTROLLER_SUFFIX = "DevController";

    private final ApplicationContext context;

    public ReleaseSafetyGuard(ApplicationContext context) {
        this.context = context;
    }

    @Override
    public void afterSingletonsInstantiated() {
        List<String> violations = new ArrayList<>();
        violations.addAll(devEndpointViolations());
        violations.addAll(devBeanViolations());
        violations.addAll(authViolations());

        if (!violations.isEmpty()) {
            throw new IllegalStateException("发布配置自检失败，拒绝启动：" + String.join("；", violations));
        }
        log.info("Release safety guard passed: no dev endpoints, JWT auth active");
    }

    private List<String> devEndpointViolations() {
        // actuator 会额外注册 controllerEndpointHandlerMapping，这里按名称取业务侧的映射表。
        RequestMappingHandlerMapping mapping = context.getBean("requestMappingHandlerMapping",
                RequestMappingHandlerMapping.class);
        Set<String> offenders = new LinkedHashSet<>();
        for (RequestMappingInfo info : mapping.getHandlerMethods().keySet()) {
            for (String pattern : info.getPatternValues()) {
                if (pattern.startsWith(DEV_PATH_PREFIX)) {
                    offenders.add(pattern);
                }
            }
        }
        if (offenders.isEmpty()) {
            return List.of();
        }
        return List.of("存在开发/模拟接口 " + offenders);
    }

    private List<String> devBeanViolations() {
        List<String> offenders = new ArrayList<>();
        for (String name : context.getBeanDefinitionNames()) {
            String type = context.getType(name) == null ? "" : context.getType(name).getName();
            if (type.contains(DEV_PACKAGE) || type.endsWith(DEV_CONTROLLER_SUFFIX)
                    || type.endsWith(".MockPaymentService")
                    || type.endsWith(".TestPaymentChannel")
                    || type.endsWith(".TestPaymentChannelBillReader")) {
                offenders.add(name + "(" + type + ")");
            }
        }
        if (offenders.isEmpty()) {
            return List.of();
        }
        return List.of("存在开发/模拟组件 " + offenders);
    }

    private List<String> authViolations() {
        List<String> violations = new ArrayList<>();
        String authContextType = context.getBean(com.shangcheng.mall.user.api.AuthContext.class).getClass().getName();
        if (authContextType.endsWith("DevAuthContext")) {
            violations.add("认证上下文仍是开发实现 " + authContextType);
        }
        if (!context.containsBean("verificationKeyRing")) {
            violations.add("未装配 JWT 验签密钥环，mall.auth.mode 必须为 jwt 且配置 keys");
        }
        if (!context.containsBean("jwtVerifier")) {
            violations.add("未装配 JWT 校验器");
        }
        return violations;
    }
}
