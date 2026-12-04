package com.shangcheng.mall.reconciliation.bill;

import java.time.LocalDate;
import java.util.List;

import com.shangcheng.mall.payment.channel.TestPaymentChannel;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Demo/test bill reader backed by {@link TestPaymentChannel} in-memory ledger.
 * Enables {@code POST /api/v1/admin/reconciliation/batches/fetch} in dev and test profiles.
 */
@Profile({"dev", "test"})
@Component
public class TestPaymentChannelBillReader implements ChannelBillReaderPort {

    private final TestPaymentChannel testPaymentChannel;

    public TestPaymentChannelBillReader(TestPaymentChannel testPaymentChannel) {
        this.testPaymentChannel = testPaymentChannel;
    }

    @Override
    public String channelCode() {
        return TestPaymentChannel.CHANNEL_CODE;
    }

    @Override
    public List<ChannelBillRecord> fetchBill(String merchantId, LocalDate billDate, String currency) {
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("ChannelBillReaderPort must NOT be invoked inside an active DB transaction");
        }
        return testPaymentChannel.listBillRecords(merchantId, billDate, currency);
    }
}
