package com.shangcheng.mall.payment.channel;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

import com.shangcheng.mall.order.domain.TradeException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class PaymentChannelRegistry {

    private final Map<String, PaymentChannelPort> channelsByCode;
    private final String defaultChannelCode;

    public PaymentChannelRegistry(List<PaymentChannelPort> channels,
                                  @Value("${mall.payment.default-channel:}") String defaultChannelCode) {
        this.channelsByCode = channels.stream()
                .collect(Collectors.toMap(PaymentChannelPort::channelCode, Function.identity()));
        this.defaultChannelCode = defaultChannelCode;
    }

    public Optional<PaymentChannelPort> defaultChannel() {
        return Optional.ofNullable(channelsByCode.get(defaultChannelCode));
    }

    public PaymentChannelPort getRequired(String channelCode) {
        PaymentChannelPort port = channelsByCode.get(channelCode);
        if (port == null) {
            throw TradeException.badRequest("UNSUPPORTED_PAYMENT_CHANNEL",
                    "Unsupported payment channel: " + channelCode);
        }
        return port;
    }

    public boolean supports(String channelCode) {
        return channelCode != null && channelsByCode.containsKey(channelCode);
    }
}
