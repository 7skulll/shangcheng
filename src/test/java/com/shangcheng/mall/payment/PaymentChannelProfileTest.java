package com.shangcheng.mall.payment;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.shangcheng.mall.payment.channel.TestPaymentChannel;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

class PaymentChannelProfileTest {

    @Test
    void releaseProfileDoesNotRegisterTestPaymentChannel() {
        new ApplicationContextRunner()
                .withInitializer(context -> context.getEnvironment().setActiveProfiles("release"))
                .withBean(ObjectMapper.class)
                .withUserConfiguration(TestPaymentChannel.class)
                .run(context -> assertThat(context)
                        .doesNotHaveBean(TestPaymentChannel.class));
    }
}
