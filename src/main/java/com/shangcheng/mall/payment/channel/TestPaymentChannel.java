package com.shangcheng.mall.payment.channel;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.shangcheng.mall.order.domain.TradeException;
import com.shangcheng.mall.reconciliation.bill.ChannelBillRecord;
import com.shangcheng.mall.reconciliation.domain.ReconciliationBizType;
import com.shangcheng.mall.payment.channel.PaymentChannelModels.CallbackBizType;
import com.shangcheng.mall.payment.channel.PaymentChannelModels.ChannelCallbackRawRequest;
import com.shangcheng.mall.payment.channel.PaymentChannelModels.ChannelCloseOutcome;
import com.shangcheng.mall.payment.channel.PaymentChannelModels.ChannelClosePaymentRequest;
import com.shangcheng.mall.payment.channel.PaymentChannelModels.ChannelCloseResult;
import com.shangcheng.mall.payment.channel.PaymentChannelModels.ChannelCreatePaymentRequest;
import com.shangcheng.mall.payment.channel.PaymentChannelModels.ChannelCreateRefundRequest;
import com.shangcheng.mall.payment.channel.PaymentChannelModels.ChannelPaymentOutcome;
import com.shangcheng.mall.payment.channel.PaymentChannelModels.ChannelPaymentResult;
import com.shangcheng.mall.payment.channel.PaymentChannelModels.ChannelQueryPaymentRequest;
import com.shangcheng.mall.payment.channel.PaymentChannelModels.ChannelQueryRefundRequest;
import com.shangcheng.mall.payment.channel.PaymentChannelModels.ChannelRefundOutcome;
import com.shangcheng.mall.payment.channel.PaymentChannelModels.ChannelRefundResult;
import com.shangcheng.mall.payment.channel.PaymentChannelModels.VerifiedChannelCallback;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Controllable in-memory test payment channel for SC-014 verification.
 * Enforces outside-transaction invocation and HMAC-SHA256 callback signing.
 */
@Profile({"dev", "test"})
@Component
public class TestPaymentChannel implements PaymentChannelPort {

    public static final String CHANNEL_CODE = "TEST_PAY";
    public static final String MERCHANT_ID = "MCH_TEST_001";
    public static final String PRODUCT_CODE = "TEST_WEB";
    public static final String SIGNATURE_HEADER = "X-Channel-Signature";
    public static final String SIGNING_SECRET = "sc014-test-channel-secret";

    private final ObjectMapper objectMapper;
    private final Map<String, PaymentState> paymentsByNo = new ConcurrentHashMap<>();
    private final Map<String, RefundState> refundsByNo = new ConcurrentHashMap<>();
    private final Map<String, ChannelPaymentOutcome> forcedCreateOutcomeByOrder = new ConcurrentHashMap<>();
    private final Map<String, ChannelPaymentOutcome> forcedQueryOutcomeByPayment = new ConcurrentHashMap<>();
    private final Map<String, ChannelCloseOutcome> forcedCloseOutcomeByPayment = new ConcurrentHashMap<>();
    private final Map<String, ChannelRefundOutcome> forcedRefundOutcomeByRefund = new ConcurrentHashMap<>();
    private final Map<String, ChannelRefundOutcome> forcedRefundQueryOutcomeByRefund = new ConcurrentHashMap<>();
    private final AtomicBoolean sawActiveTransaction = new AtomicBoolean(false);
    private final AtomicInteger createPaymentCalls = new AtomicInteger(0);
    private final AtomicInteger createRefundCalls = new AtomicInteger(0);

    public TestPaymentChannel(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    public String channelCode() {
        return CHANNEL_CODE;
    }

    @Override
    public String merchantId() {
        return MERCHANT_ID;
    }

    @Override
    public String productCode() {
        return PRODUCT_CODE;
    }

    @Override
    public ChannelPaymentResult createPayment(ChannelCreatePaymentRequest request) {
        recordTxCheck();
        createPaymentCalls.incrementAndGet();
        ChannelPaymentOutcome forced = forcedCreateOutcomeByOrder.remove(request.orderNo());
        if (forced == ChannelPaymentOutcome.UNKNOWN) {
            return new ChannelPaymentResult(ChannelPaymentOutcome.UNKNOWN, null, null,
                    request.amount(), request.currency(), null, "Simulated create timeout");
        }
        if (forced == ChannelPaymentOutcome.FAILED) {
            return new ChannelPaymentResult(ChannelPaymentOutcome.FAILED, null, null,
                    request.amount(), request.currency(), null, "Simulated channel rejection");
        }

        PaymentState state = paymentsByNo.computeIfAbsent(request.paymentNo(), k -> new PaymentState(
                request.paymentNo(),
                request.orderNo(),
                "CH_TX_" + request.paymentNo(),
                "/api/v1/dev/payments/" + request.paymentNo() + "/cashier",
                request.amount(),
                request.currency(),
                forced == ChannelPaymentOutcome.SUCCEEDED ? ChannelPaymentOutcome.SUCCEEDED : ChannelPaymentOutcome.PENDING,
                forced == ChannelPaymentOutcome.SUCCEEDED ? Instant.now() : null));
        return toPaymentResult(state);
    }

    @Override
    public ChannelPaymentResult queryPayment(ChannelQueryPaymentRequest request) {
        recordTxCheck();
        ChannelPaymentOutcome forced = forcedQueryOutcomeByPayment.get(request.paymentNo());
        PaymentState state = paymentsByNo.get(request.paymentNo());
        if (forced == ChannelPaymentOutcome.UNKNOWN) {
            return new ChannelPaymentResult(ChannelPaymentOutcome.UNKNOWN,
                    state == null ? request.channelTradeNo() : state.channelTradeNo,
                    null, state == null ? null : state.amount, state == null ? null : state.currency,
                    null, "Simulated query timeout");
        }
        if (state == null) {
            return new ChannelPaymentResult(ChannelPaymentOutcome.CLOSED, request.channelTradeNo(), null,
                    null, null, null, "Not found at channel (treated as closed)");
        }
        if (forced != null) {
            state.outcome = forced;
            if (forced == ChannelPaymentOutcome.SUCCEEDED && state.paidAt == null) {
                state.paidAt = Instant.now();
            }
        }
        return toPaymentResult(state);
    }

    @Override
    public ChannelCloseResult closePayment(ChannelClosePaymentRequest request) {
        recordTxCheck();
        ChannelCloseOutcome forced = forcedCloseOutcomeByPayment.get(request.paymentNo());
        PaymentState state = paymentsByNo.get(request.paymentNo());
        if (forced == ChannelCloseOutcome.UNKNOWN) {
            return new ChannelCloseResult(ChannelCloseOutcome.UNKNOWN,
                    state == null ? request.channelTradeNo() : state.channelTradeNo,
                    null, "Simulated close timeout");
        }
        if (forced == ChannelCloseOutcome.ALREADY_PAID) {
            if (state != null) {
                state.outcome = ChannelPaymentOutcome.SUCCEEDED;
                if (state.paidAt == null) {
                    state.paidAt = Instant.now();
                }
                return new ChannelCloseResult(ChannelCloseOutcome.ALREADY_PAID, state.channelTradeNo, state.paidAt, null);
            }
            return new ChannelCloseResult(ChannelCloseOutcome.ALREADY_PAID,
                    "CH_TX_" + request.paymentNo(), Instant.now(), null);
        }
        if (state != null) {
            if (state.outcome == ChannelPaymentOutcome.SUCCEEDED) {
                return new ChannelCloseResult(ChannelCloseOutcome.ALREADY_PAID, state.channelTradeNo, state.paidAt, null);
            }
            state.outcome = ChannelPaymentOutcome.CLOSED;
            return new ChannelCloseResult(ChannelCloseOutcome.CLOSED, state.channelTradeNo, null, null);
        }
        return new ChannelCloseResult(ChannelCloseOutcome.CLOSED, request.channelTradeNo(), null, null);
    }

    @Override
    public ChannelRefundResult createRefund(ChannelCreateRefundRequest request) {
        recordTxCheck();
        createRefundCalls.incrementAndGet();
        ChannelRefundOutcome forced = forcedRefundOutcomeByRefund.remove(request.refundNo());
        if (forced == null) {
            forced = forcedRefundOutcomeByRefund.remove(request.aftersaleNo());
        }
        if (forced == ChannelRefundOutcome.UNKNOWN) {
            return new ChannelRefundResult(ChannelRefundOutcome.UNKNOWN, null,
                    request.refundAmount(), request.currency(), null, "Simulated refund timeout");
        }
        if (forced == ChannelRefundOutcome.FAILED) {
            return new ChannelRefundResult(ChannelRefundOutcome.FAILED, null,
                    request.refundAmount(), request.currency(), null, "Simulated refund rejected");
        }
        ChannelRefundOutcome initial = (forced == ChannelRefundOutcome.PROCESSING)
                ? ChannelRefundOutcome.PROCESSING
                : ChannelRefundOutcome.SUCCEEDED;
        RefundState state = refundsByNo.computeIfAbsent(request.refundNo(), k -> new RefundState(
                request.refundNo(),
                request.orderNo(),
                "CH_RF_" + request.refundNo(),
                request.refundAmount(),
                request.currency(),
                initial,
                initial == ChannelRefundOutcome.SUCCEEDED ? Instant.now() : null));
        return toRefundResult(state);
    }

    @Override
    public ChannelRefundResult queryRefund(ChannelQueryRefundRequest request) {
        recordTxCheck();
        ChannelRefundOutcome forced = forcedRefundQueryOutcomeByRefund.get(request.refundNo());
        RefundState state = refundsByNo.get(request.refundNo());
        if (forced == ChannelRefundOutcome.UNKNOWN) {
            return new ChannelRefundResult(ChannelRefundOutcome.UNKNOWN,
                    state == null ? request.channelRefundNo() : state.channelRefundNo,
                    state == null ? null : state.amount,
                    state == null ? null : state.currency,
                    null, "Simulated refund query timeout");
        }
        if (state == null) {
            return new ChannelRefundResult(ChannelRefundOutcome.UNKNOWN, request.channelRefundNo(),
                    null, null, null, "Refund not found at channel");
        }
        if (forced != null) {
            state.outcome = forced;
            if (forced == ChannelRefundOutcome.SUCCEEDED && state.refundedAt == null) {
                state.refundedAt = Instant.now();
            }
        }
        return toRefundResult(state);
    }

    @Override
    public VerifiedChannelCallback verifyCallback(ChannelCallbackRawRequest rawRequest) {
        recordTxCheck();
        String sig = rawRequest.headers() == null ? null : rawRequest.headers().get(SIGNATURE_HEADER);
        if (sig == null || sig.isBlank()) {
            throw TradeException.badRequest("INVALID_CALLBACK_SIGNATURE", "Missing callback signature");
        }
        String expected = sign(rawRequest.rawBody());
        if (!MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8), sig.getBytes(StandardCharsets.UTF_8))) {
            throw TradeException.badRequest("INVALID_CALLBACK_SIGNATURE", "Callback signature verification failed");
        }
        try {
            JsonNode root = objectMapper.readTree(rawRequest.rawBody());
            return new VerifiedChannelCallback(
                    root.get("callbackEventId").asText(),
                    CallbackBizType.valueOf(root.get("bizType").asText()),
                    root.get("bizNo").asText(),
                    root.get("orderNo").asText(),
                    root.get("channel").asText(),
                    root.get("merchantId").asText(),
                    root.get("channelTradeNo").asText(),
                    root.get("amount").asLong(),
                    root.get("currency").asText(),
                    root.get("outcome").asText(),
                    Instant.parse(root.get("occurredAt").asText()));
        } catch (Exception ex) {
            throw TradeException.badRequest("INVALID_CALLBACK_PAYLOAD", "Malformed callback payload: " + ex.getMessage());
        }
    }

    public static String sign(String rawBody) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(SIGNING_SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] digest = mac.doFinal(rawBody.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to sign test callback", ex);
        }
    }

    // ---- Test & demo control helpers ----

    public record PaymentSnapshot(
            String paymentNo,
            String orderNo,
            String channelTradeNo,
            String payUrl,
            long amount,
            String currency,
            ChannelPaymentOutcome outcome,
            Instant paidAt) {
    }

    public Optional<PaymentSnapshot> findPaymentSnapshot(String paymentNo) {
        PaymentState s = paymentsByNo.get(paymentNo);
        if (s == null) {
            return Optional.empty();
        }
        return Optional.of(new PaymentSnapshot(
                s.paymentNo, s.orderNo, s.channelTradeNo, s.payUrl, s.amount, s.currency, s.outcome, s.paidAt));
    }

    public PaymentSnapshot hydratePaymentIfAbsent(String paymentNo,
                                                  String orderNo,
                                                  String channelTradeNo,
                                                  long amount,
                                                  String currency,
                                                  ChannelPaymentOutcome outcome,
                                                  Instant paidAt) {
        String effectiveTradeNo = (channelTradeNo == null || channelTradeNo.isBlank())
                ? "CH_TX_" + paymentNo : channelTradeNo;
        PaymentState s = paymentsByNo.computeIfAbsent(paymentNo, k -> new PaymentState(
                paymentNo,
                orderNo,
                effectiveTradeNo,
                "/api/v1/dev/payments/" + paymentNo + "/cashier",
                amount,
                currency,
                outcome,
                paidAt));
        return new PaymentSnapshot(
                s.paymentNo, s.orderNo, s.channelTradeNo, s.payUrl, s.amount, s.currency, s.outcome, s.paidAt);
    }

    public void simulateBuyerPaid(String paymentNo) {
        PaymentState state = paymentsByNo.get(paymentNo);
        if (state != null) {
            state.outcome = ChannelPaymentOutcome.SUCCEEDED;
            if (state.paidAt == null) {
                state.paidAt = Instant.now();
            }
        }
    }

    public void simulateBuyerFailed(String paymentNo) {
        PaymentState state = paymentsByNo.get(paymentNo);
        if (state != null && state.outcome != ChannelPaymentOutcome.SUCCEEDED) {
            state.outcome = ChannelPaymentOutcome.FAILED;
        }
    }

    public List<ChannelBillRecord> listBillRecords(String merchantId, LocalDate billDate, String currency) {
        recordTxCheck();
        if (!MERCHANT_ID.equals(merchantId)) {
            return List.of();
        }
        String normalizedCurrency = currency == null ? "CNY" : currency.trim().toUpperCase();
        List<ChannelBillRecord> records = new ArrayList<>();
        for (PaymentState p : paymentsByNo.values()) {
            if (p.outcome == ChannelPaymentOutcome.SUCCEEDED
                    && p.paidAt != null
                    && normalizedCurrency.equalsIgnoreCase(p.currency)
                    && p.paidAt.atOffset(ZoneOffset.UTC).toLocalDate().equals(billDate)) {
                records.add(new ChannelBillRecord(
                        ReconciliationBizType.PAYMENT,
                        p.paymentNo,
                        p.channelTradeNo,
                        p.orderNo,
                        p.amount,
                        p.currency,
                        "SUCCEEDED",
                        p.paidAt));
            }
        }
        for (RefundState r : refundsByNo.values()) {
            if (r.outcome == ChannelRefundOutcome.SUCCEEDED
                    && r.refundedAt != null
                    && normalizedCurrency.equalsIgnoreCase(r.currency)
                    && r.refundedAt.atOffset(ZoneOffset.UTC).toLocalDate().equals(billDate)) {
                records.add(new ChannelBillRecord(
                        ReconciliationBizType.REFUND,
                        r.refundNo,
                        r.channelRefundNo,
                        r.orderNo,
                        r.amount,
                        r.currency,
                        "SUCCEEDED",
                        r.refundedAt));
            }
        }
        return records;
    }

    public void simulateRefundSucceeded(String refundNo) {
        RefundState state = refundsByNo.get(refundNo);
        if (state != null) {
            state.outcome = ChannelRefundOutcome.SUCCEEDED;
            state.refundedAt = Instant.now();
        }
    }

    public void forceNextCreateOutcome(String orderNo, ChannelPaymentOutcome outcome) {
        forcedCreateOutcomeByOrder.put(orderNo, outcome);
    }

    public void forceQueryOutcome(String paymentNo, ChannelPaymentOutcome outcome) {
        if (outcome == null) {
            forcedQueryOutcomeByPayment.remove(paymentNo);
        } else {
            forcedQueryOutcomeByPayment.put(paymentNo, outcome);
        }
    }

    public void forceCloseOutcome(String paymentNo, ChannelCloseOutcome outcome) {
        if (outcome == null) {
            forcedCloseOutcomeByPayment.remove(paymentNo);
        } else {
            forcedCloseOutcomeByPayment.put(paymentNo, outcome);
        }
    }

    public void forceNextRefundOutcome(String key, ChannelRefundOutcome outcome) {
        forcedRefundOutcomeByRefund.put(key, outcome);
    }

    public void forceRefundQueryOutcome(String refundNo, ChannelRefundOutcome outcome) {
        if (outcome == null) {
            forcedRefundQueryOutcomeByRefund.remove(refundNo);
        } else {
            forcedRefundQueryOutcomeByRefund.put(refundNo, outcome);
        }
    }

    public boolean sawActiveTransaction() {
        return sawActiveTransaction.get();
    }

    public int getCreatePaymentCalls() {
        return createPaymentCalls.get();
    }

    public int getCreateRefundCalls() {
        return createRefundCalls.get();
    }

    public void reset() {
        paymentsByNo.clear();
        refundsByNo.clear();
        forcedCreateOutcomeByOrder.clear();
        forcedQueryOutcomeByPayment.clear();
        forcedCloseOutcomeByPayment.clear();
        forcedRefundOutcomeByRefund.clear();
        forcedRefundQueryOutcomeByRefund.clear();
        sawActiveTransaction.set(false);
        createPaymentCalls.set(0);
        createRefundCalls.set(0);
    }

    private void recordTxCheck() {
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            sawActiveTransaction.set(true);
            throw new IllegalStateException("PaymentChannelPort must NOT be invoked inside an active DB transaction");
        }
    }

    private static ChannelPaymentResult toPaymentResult(PaymentState s) {
        return new ChannelPaymentResult(s.outcome, s.channelTradeNo, s.payUrl, s.amount, s.currency, s.paidAt, null);
    }

    private static ChannelRefundResult toRefundResult(RefundState s) {
        return new ChannelRefundResult(s.outcome, s.channelRefundNo, s.amount, s.currency, s.refundedAt, null);
    }

    private static final class PaymentState {
        final String paymentNo;
        final String orderNo;
        final String channelTradeNo;
        final String payUrl;
        final long amount;
        final String currency;
        volatile ChannelPaymentOutcome outcome;
        volatile Instant paidAt;

        PaymentState(String paymentNo, String orderNo, String channelTradeNo, String payUrl,
                     long amount, String currency, ChannelPaymentOutcome outcome, Instant paidAt) {
            this.paymentNo = paymentNo;
            this.orderNo = orderNo;
            this.channelTradeNo = channelTradeNo;
            this.payUrl = payUrl;
            this.amount = amount;
            this.currency = currency;
            this.outcome = outcome;
            this.paidAt = paidAt;
        }
    }

    private static final class RefundState {
        final String refundNo;
        final String orderNo;
        final String channelRefundNo;
        final long amount;
        final String currency;
        volatile ChannelRefundOutcome outcome;
        volatile Instant refundedAt;

        RefundState(String refundNo, String orderNo, String channelRefundNo, long amount, String currency,
                    ChannelRefundOutcome outcome, Instant refundedAt) {
            this.refundNo = refundNo;
            this.orderNo = orderNo;
            this.channelRefundNo = channelRefundNo;
            this.amount = amount;
            this.currency = currency;
            this.outcome = outcome;
            this.refundedAt = refundedAt;
        }
    }
}
