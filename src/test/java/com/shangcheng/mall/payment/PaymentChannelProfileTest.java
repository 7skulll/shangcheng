package com.shangcheng.mall.payment;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.shangcheng.mall.payment.channel.PaymentChannelRegistry;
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
                .withPropertyValues("mall.payment.default-channel=TEST_PAY")
                .withUserConfiguration(TestPaymentChannel.class, PaymentChannelRegistry.class)
                .run(context -> {
                    assertThat(context).doesNotHaveBean(TestPaymentChannel.class);
                    var registry = context.getBean(PaymentChannelRegistry.class);
                    assertThat(registry.defaultChannel()).isEmpty();
                    assertThat(registry.supports(TestPaymentChannel.CHANNEL_CODE)).isFalse();
                });
    }
}
