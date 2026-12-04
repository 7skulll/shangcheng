package com.shangcheng.mall.payment.web;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.shangcheng.mall.aftersale.domain.AftersaleTicketEntity;
import com.shangcheng.mall.aftersale.mapper.AftersaleTicketMapper;
import com.shangcheng.mall.order.api.RefundExecutionResult;
import com.shangcheng.mall.order.domain.TradeException;
import com.shangcheng.mall.order.domain.TradeOrderEntity;
import com.shangcheng.mall.order.mapper.TradeOrderMapper;
import com.shangcheng.mall.payment.channel.PaymentChannelModels.CallbackBizType;
import com.shangcheng.mall.payment.channel.PaymentChannelModels.ChannelCallbackRawRequest;
import com.shangcheng.mall.payment.channel.PaymentChannelModels.ChannelPaymentOutcome;
import com.shangcheng.mall.payment.channel.TestPaymentChannel;
import com.shangcheng.mall.payment.domain.PaymentRecordEntity;
import com.shangcheng.mall.payment.domain.PaymentStatus;
import com.shangcheng.mall.payment.mapper.PaymentRecordMapper;
import com.shangcheng.mall.payment.service.PaymentOrchestrationService;
import com.shangcheng.mall.user.api.AuthContext;
import com.shangcheng.mall.user.api.UserRole;
import org.springframework.context.annotation.Profile;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.HtmlUtils;

/**
 * 演示支付收银台与模拟渠道回调触发入口（仅 dev/test 环境生效，release 环境由 ReleaseSafetyGuard 拦截）。
 * 让演示环境可直接通过标准支付/回调/退款/对账链路完成全流程闭环。
 */
@Profile({"dev", "test"})
@RestController
@RequestMapping("/api/v1/dev/payments")
public class DevDemoPaymentController {

    private final TestPaymentChannel testPaymentChannel;
    private final PaymentOrchestrationService paymentOrchestrationService;
    private final PaymentRecordMapper paymentRecordMapper;
    private final TradeOrderMapper orderMapper;
    private final AftersaleTicketMapper aftersaleTicketMapper;
    private final AuthContext authContext;
    private final ObjectMapper objectMapper;

    public DevDemoPaymentController(TestPaymentChannel testPaymentChannel,
                                    PaymentOrchestrationService paymentOrchestrationService,
                                    PaymentRecordMapper paymentRecordMapper,
                                    TradeOrderMapper orderMapper,
                                    AftersaleTicketMapper aftersaleTicketMapper,
                                    AuthContext authContext,
                                    ObjectMapper objectMapper) {
        this.testPaymentChannel = testPaymentChannel;
        this.paymentOrchestrationService = paymentOrchestrationService;
        this.paymentRecordMapper = paymentRecordMapper;
        this.orderMapper = orderMapper;
        this.aftersaleTicketMapper = aftersaleTicketMapper;
        this.authContext = authContext;
        this.objectMapper = objectMapper;
    }

    public record DemoPaymentActionResponse(
            String paymentNo,
            String orderNo,
            String channel,
            String channelTradeNo,
            String channelOutcome,
            boolean callbackSent,
            String callbackEventId,
            String paymentStatus,
            String orderStatus) {
    }

    @GetMapping(value = "/{paymentNo}/cashier", produces = MediaType.TEXT_HTML_VALUE)
    public String cashierPage(@PathVariable String paymentNo) {
        TestPaymentChannel.PaymentSnapshot snapshot = resolveOrHydrateSnapshot(paymentNo);
        PaymentRecordEntity record = paymentRecordMapper.findByPaymentNo(paymentNo);
        String localStatus = record == null ? snapshot.outcome().name() : record.getStatus();
        String amountYuan = String.format("%.2f", snapshot.amount() / 100.0);
        String safePaymentNo = HtmlUtils.htmlEscape(snapshot.paymentNo());
        String safeOrderNo = HtmlUtils.htmlEscape(snapshot.orderNo());
        String safeCurrency = HtmlUtils.htmlEscape(snapshot.currency());
        String safeStatus = HtmlUtils.htmlEscape(localStatus);

        return """
                <!DOCTYPE html>
                <html lang="zh-CN">
                <head>
                  <meta charset="UTF-8" />
                  <meta name="viewport" content="width=device-width, initial-scale=1.0" />
                  <title>商城演示收银台 - %s</title>
                  <style>
                    body { font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", sans-serif; background: #f5f7fa; margin: 0; padding: 40px 16px; color: #1f2937; }
                    .card { max-width: 460px; margin: 0 auto; background: #fff; border-radius: 12px; padding: 28px; box-shadow: 0 8px 24px rgba(15,23,42,.08); }
                    h1 { margin: 0 0 8px; font-size: 20px; }
                    .tag { display: inline-block; background: #fef3c7; color: #92400e; font-size: 12px; padding: 2px 8px; border-radius: 999px; margin-bottom: 18px; }
                    .row { display: flex; justify-content: space-between; padding: 8px 0; border-bottom: 1px solid #f1f5f9; font-size: 14px; }
                    .amount { font-size: 24px; font-weight: 700; color: #111827; margin: 16px 0; }
                    .actions { display: flex; gap: 12px; margin-top: 20px; }
                    button { flex: 1; padding: 12px; border: 0; border-radius: 8px; font-size: 14px; font-weight: 600; cursor: pointer; }
                    .ok { background: #16a34a; color: #fff; }
                    .fail { background: #ef4444; color: #fff; }
                    pre { margin-top: 18px; background: #0f172a; color: #e2e8f0; padding: 12px; border-radius: 8px; font-size: 12px; overflow-x: auto; display: none; }
                  </style>
                </head>
                <body>
                  <div class="card">
                    <h1>商城演示收银台（TEST_PAY）</h1>
                    <div class="tag">仅用于开发/演示环境，不涉及真实资金</div>
                    <div class="amount">%s %s</div>
                    <div class="row"><span>支付单号</span><span>%s</span></div>
                    <div class="row"><span>订单号</span><span>%s</span></div>
                    <div class="row"><span>当前状态</span><span id="status">%s</span></div>
                    <div class="actions">
                      <button class="ok" onclick="trigger('confirm')">模拟支付成功</button>
                      <button class="fail" onclick="trigger('fail')">模拟支付失败</button>
                    </div>
                    <pre id="out"></pre>
                  </div>
                  <script>
                    async function trigger(action) {
                      const out = document.getElementById('out');
                      out.style.display = 'block';
                      out.textContent = '提交中...';
                      const res = await fetch('/api/v1/dev/payments/%s/' + action + '?sendCallback=true', { method: 'POST' });
                      const data = await res.json();
                      out.textContent = JSON.stringify(data, null, 2);
                      if (data.paymentStatus) document.getElementById('status').textContent = data.paymentStatus;
                    }
                  </script>
                </body>
                </html>
                """.formatted(safePaymentNo, safeCurrency, amountYuan, safePaymentNo, safeOrderNo, safeStatus, safePaymentNo);
    }

    @PostMapping("/{paymentNo}/confirm")
    public DemoPaymentActionResponse confirmPayment(
            @PathVariable String paymentNo,
            @RequestParam(defaultValue = "true") boolean sendCallback) {
        TestPaymentChannel.PaymentSnapshot snapshot = resolveOrHydrateSnapshot(paymentNo);
        testPaymentChannel.simulateBuyerPaid(paymentNo);
        TestPaymentChannel.PaymentSnapshot paid = testPaymentChannel.findPaymentSnapshot(paymentNo).orElse(snapshot);

        String callbackEventId = null;
        if (sendCallback) {
            callbackEventId = "demo-cb-pay-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
            deliverSignedCallback(
                    callbackEventId,
                    CallbackBizType.PAYMENT,
                    paid.paymentNo(),
                    paid.orderNo(),
                    paid.channelTradeNo(),
                    paid.amount(),
                    paid.currency(),
                    "SUCCEEDED",
                    paid.paidAt() == null ? Instant.now() : paid.paidAt());
        }

        return buildActionResponse(paid, sendCallback, callbackEventId);
    }

    @PostMapping("/{paymentNo}/fail")
    public DemoPaymentActionResponse failPayment(
            @PathVariable String paymentNo,
            @RequestParam(defaultValue = "true") boolean sendCallback) {
        TestPaymentChannel.PaymentSnapshot snapshot = resolveOrHydrateSnapshot(paymentNo);
        testPaymentChannel.simulateBuyerFailed(paymentNo);
        TestPaymentChannel.PaymentSnapshot updated = testPaymentChannel.findPaymentSnapshot(paymentNo).orElse(snapshot);

        String callbackEventId = null;
        if (sendCallback && updated.outcome() == ChannelPaymentOutcome.FAILED) {
            callbackEventId = "demo-cb-fail-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
            deliverSignedCallback(
                    callbackEventId,
                    CallbackBizType.PAYMENT,
                    updated.paymentNo(),
                    updated.orderNo(),
                    updated.channelTradeNo(),
                    updated.amount(),
                    updated.currency(),
                    "FAILED",
                    Instant.now());
        }

        return buildActionResponse(updated, sendCallback, callbackEventId);
    }

    @PostMapping("/refunds/{aftersaleNo}")
    public RefundExecutionResult executeDemoChannelRefund(@PathVariable String aftersaleNo) {
        authContext.requireRole(UserRole.ADMIN);
        AftersaleTicketEntity ticket = aftersaleTicketMapper.findByAftersaleNo(aftersaleNo);
        if (ticket == null) {
            throw TradeException.notFound("AFTERSALE_NOT_FOUND", "Aftersale ticket not found: " + aftersaleNo);
        }
        return paymentOrchestrationService.executeChannelRefund(ticket.getOrderNo(), aftersaleNo);
    }

    private TestPaymentChannel.PaymentSnapshot resolveOrHydrateSnapshot(String paymentNo) {
        return testPaymentChannel.findPaymentSnapshot(paymentNo)
                .orElseGet(() -> {
                    PaymentRecordEntity record = paymentRecordMapper.findByPaymentNo(paymentNo);
                    if (record == null) {
                        throw TradeException.notFound("PAYMENT_NOT_FOUND", "Payment not found: " + paymentNo);
                    }
                    if (!TestPaymentChannel.CHANNEL_CODE.equals(record.getChannel())) {
                        throw TradeException.badRequest("UNSUPPORTED_DEMO_CHANNEL",
                                "Demo payment action only supports TEST_PAY, got: " + record.getChannel());
                    }
                    ChannelPaymentOutcome outcome = switch (PaymentStatus.valueOf(record.getStatus())) {
                        case SUCCEEDED -> ChannelPaymentOutcome.SUCCEEDED;
                        case CLOSED -> ChannelPaymentOutcome.CLOSED;
                        case FAILED -> ChannelPaymentOutcome.FAILED;
                        case PENDING, VERIFYING -> ChannelPaymentOutcome.PENDING;
                    };
                    Instant paidAt = record.getPaidAt() == null ? null : record.getPaidAt().toInstant(ZoneOffset.UTC);
                    return testPaymentChannel.hydratePaymentIfAbsent(
                            record.getPaymentNo(),
                            record.getOrderNo(),
                            record.getChannelTradeNo(),
                            record.getAmount(),
                            record.getCurrency(),
                            outcome,
                            paidAt);
                });
    }

    private void deliverSignedCallback(String callbackEventId,
                                       CallbackBizType bizType,
                                       String bizNo,
                                       String orderNo,
                                       String channelTradeNo,
                                       long amount,
                                       String currency,
                                       String outcome,
                                       Instant occurredAt) {
        try {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("callbackEventId", callbackEventId);
            payload.put("bizType", bizType.name());
            payload.put("bizNo", bizNo);
            payload.put("orderNo", orderNo);
            payload.put("channel", TestPaymentChannel.CHANNEL_CODE);
            payload.put("merchantId", TestPaymentChannel.MERCHANT_ID);
            payload.put("channelTradeNo", channelTradeNo);
            payload.put("amount", amount);
            payload.put("currency", currency);
            payload.put("outcome", outcome);
            payload.put("occurredAt", occurredAt.toString());

            String rawBody = objectMapper.writeValueAsString(payload);
            String signature = TestPaymentChannel.sign(rawBody);
            paymentOrchestrationService.handleCallback(
                    TestPaymentChannel.CHANNEL_CODE,
                    new ChannelCallbackRawRequest(
                            TestPaymentChannel.CHANNEL_CODE,
                            Map.of(TestPaymentChannel.SIGNATURE_HEADER, signature),
                            rawBody));
        } catch (TradeException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to build demo payment callback", ex);
        }
    }

    private DemoPaymentActionResponse buildActionResponse(TestPaymentChannel.PaymentSnapshot snapshot,
                                                          boolean callbackSent,
                                                          String callbackEventId) {
        PaymentRecordEntity record = paymentRecordMapper.findByPaymentNo(snapshot.paymentNo());
        TradeOrderEntity order = orderMapper.findByOrderNo(snapshot.orderNo());
        return new DemoPaymentActionResponse(
                snapshot.paymentNo(),
                snapshot.orderNo(),
                TestPaymentChannel.CHANNEL_CODE,
                snapshot.channelTradeNo(),
                snapshot.outcome().name(),
                callbackSent,
                callbackEventId,
                record == null ? null : record.getStatus(),
                order == null ? null : order.getStatus());
    }
}
