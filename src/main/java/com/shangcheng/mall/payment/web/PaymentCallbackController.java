package com.shangcheng.mall.payment.web;

import java.util.Map;

import com.shangcheng.mall.payment.channel.PaymentChannelModels.ChannelCallbackRawRequest;
import com.shangcheng.mall.payment.service.PaymentOrchestrationService;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/payments/callbacks")
public class PaymentCallbackController {

    private final PaymentOrchestrationService paymentService;

    public PaymentCallbackController(PaymentOrchestrationService paymentService) {
        this.paymentService = paymentService;
    }

    @PostMapping("/{channel}")
    public PaymentDtos.CallbackAckResponse receiveCallback(
            @PathVariable String channel,
            @RequestHeader Map<String, String> headers,
            @RequestBody String rawBody) {
        return paymentService.handleCallback(channel, new ChannelCallbackRawRequest(channel, headers, rawBody));
    }
}
