package com.shangcheng.mall.reconciliation.bill;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import com.shangcheng.mall.order.domain.TradeException;
import com.shangcheng.mall.reconciliation.domain.ReconciliationBizType;
import org.springframework.stereotype.Component;

/**
 * Parses standard CSV channel bills into normalized ChannelBillRecord entries.
 * Expected columns: bizType,localBizNo,channelTradeNo,orderNo,amount,currency,channelStatus,occurredAt
 */
@Component
public class ChannelBillParser {

    public List<ChannelBillRecord> parseCsv(String csvContent) {
        if (csvContent == null || csvContent.isBlank()) {
            return List.of();
        }
        String[] lines = csvContent.split("\\r?\\n");
        List<ChannelBillRecord> records = new ArrayList<>();
        int lineNum = 0;
        for (String rawLine : lines) {
            lineNum++;
            String line = rawLine.trim();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            if (lineNum == 1 && line.toLowerCase().startsWith("biztype,")) {
                continue;
            }
            String[] cols = line.split(",", -1);
            if (cols.length < 8) {
                throw TradeException.badRequest("INVALID_BILL_CSV",
                        "Bill CSV line " + lineNum + " expected 8 columns, got " + cols.length);
            }
            try {
                ReconciliationBizType bizType = ReconciliationBizType.valueOf(cols[0].trim().toUpperCase());
                String localBizNo = blankToNull(cols[1]);
                String channelTradeNo = blankToNull(cols[2]);
                String orderNo = blankToNull(cols[3]);
                long amount = Long.parseLong(cols[4].trim());
                if (amount < 0) {
                    throw new IllegalArgumentException("amount must be >= 0");
                }
                String currency = cols[5].trim().toUpperCase();
                if (currency.isEmpty()) {
                    throw new IllegalArgumentException("currency is required");
                }
                String channelStatus = cols[6].trim().toUpperCase();
                if (channelStatus.isEmpty()) {
                    throw new IllegalArgumentException("channelStatus is required");
                }
                Instant occurredAt = Instant.parse(cols[7].trim());
                records.add(new ChannelBillRecord(
                        bizType, localBizNo, channelTradeNo, orderNo,
                        amount, currency, channelStatus, occurredAt));
            } catch (TradeException ex) {
                throw ex;
            } catch (Exception ex) {
                throw TradeException.badRequest("INVALID_BILL_CSV",
                        "Failed to parse bill CSV line " + lineNum + ": " + ex.getMessage());
            }
        }
        return records;
    }

    private static String blankToNull(String s) {
        if (s == null) {
            return null;
        }
        String trimmed = s.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
