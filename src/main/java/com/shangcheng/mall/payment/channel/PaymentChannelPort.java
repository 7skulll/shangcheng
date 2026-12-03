package com.shangcheng.mall.payment.channel;

import com.shangcheng.mall.payment.channel.PaymentChannelModels.ChannelCallbackRawRequest;
import com.shangcheng.mall.payment.channel.PaymentChannelModels.ChannelClosePaymentRequest;
import com.shangcheng.mall.payment.channel.PaymentChannelModels.ChannelCloseResult;
import com.shangcheng.mall.payment.channel.PaymentChannelModels.ChannelCreatePaymentRequest;
import com.shangcheng.mall.payment.channel.PaymentChannelModels.ChannelCreateRefundRequest;
import com.shangcheng.mall.payment.channel.PaymentChannelModels.ChannelPaymentResult;
import com.shangcheng.mall.payment.channel.PaymentChannelModels.ChannelQueryPaymentRequest;
import com.shangcheng.mall.payment.channel.PaymentChannelModels.ChannelQueryRefundRequest;
import com.shangcheng.mall.payment.channel.PaymentChannelModels.ChannelRefundResult;
import com.shangcheng.mall.payment.channel.PaymentChannelModels.VerifiedChannelCallback;

/**
 * Frozen payment channel adapter port (SC-014 -> SC-015).
 * All methods MUST be invoked outside database transactions.
 */
public interface PaymentChannelPort {

    String channelCode();

    String merchantId();

    String productCode();

    ChannelPaymentResult createPayment(ChannelCreatePaymentRequest request);

    ChannelPaymentResult queryPayment(ChannelQueryPaymentRequest request);

    ChannelCloseResult closePayment(ChannelClosePaymentRequest request);

    ChannelRefundResult createRefund(ChannelCreateRefundRequest request);

    ChannelRefundResult queryRefund(ChannelQueryRefundRequest request);

    VerifiedChannelCallback verifyCallback(ChannelCallbackRawRequest rawRequest);
}
