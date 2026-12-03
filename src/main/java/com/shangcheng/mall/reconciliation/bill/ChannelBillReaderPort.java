package com.shangcheng.mall.reconciliation.bill;

import java.time.LocalDate;
import java.util.List;

/**
 * Channel bill reader port for SC-015 sandbox/channel adapters to plug into SC-016 reconciliation.
 * Implementations MUST be invoked outside database transactions.
 */
public interface ChannelBillReaderPort {

    String channelCode();

    List<ChannelBillRecord> fetchBill(String merchantId, LocalDate billDate, String currency);
}
