package com.shangcheng.mall.reconciliation.bill;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

import com.shangcheng.mall.order.domain.TradeException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

@Component
public class ChannelBillReaderRegistry {

    private final Map<String, ChannelBillReaderPort> readersByChannel;

    public ChannelBillReaderRegistry(List<ChannelBillReaderPort> readers) {
        this.readersByChannel = readers.stream()
                .collect(Collectors.toUnmodifiableMap(ChannelBillReaderPort::channelCode, Function.identity()));
    }

    public Optional<ChannelBillReaderPort> find(String channelCode) {
        return Optional.ofNullable(readersByChannel.get(channelCode));
    }

    public ChannelBillReaderPort getRequired(String channelCode) {
        ChannelBillReaderPort port = readersByChannel.get(channelCode);
        if (port == null) {
            throw new TradeException(HttpStatus.SERVICE_UNAVAILABLE,
                    "BILL_READER_UNAVAILABLE",
                    "No channel bill reader registered for channel: " + channelCode);
        }
        return port;
    }
}
