package com.shangcheng.mall.messaging;

import java.time.Instant;

import com.shangcheng.mall.messaging.config.MessagingProperties;
import com.shangcheng.mall.messaging.domain.OutboxStatus;
import com.shangcheng.mall.messaging.mapper.MqConsumedEventMapper;
import com.shangcheng.mall.messaging.mapper.OutboxEventMapper;
import com.shangcheng.mall.messaging.service.OutboxRelayService;
import com.shangcheng.mall.messaging.service.TradeEventConsumerManager;
import com.shangcheng.mall.notification.channel.MockNotificationChannel;
import com.shangcheng.mall.notification.service.NotificationService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = "MALL_SC018_RESTORE_EVENT_ID", matches = ".+")
class RestoredOutboxReplayIntegrationTest {

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private OutboxEventMapper outbox;

    @Autowired
    private MqConsumedEventMapper consumed;

    @Autowired
    private OutboxRelayService relay;

    @Autowired
    private MessagingProperties messaging;

    @Autowired
    private TradeEventConsumerManager consumers;

    @Autowired
    private MockNotificationChannel channel;

    @Test
    void restoredPendingPaymentEventCanBeDeliveredAgainWithoutDuplicatingNotification() throws Exception {
        assertThat(jdbc.queryForObject("SELECT DATABASE()", String.class))
                .startsWith("mall_restore_drill_sc018_");
        String eventId = System.getenv("MALL_SC018_RESTORE_EVENT_ID");
        var entry = outbox.findByEventId(eventId);
        assertThat(entry).isNotNull();
        assertThat(entry.getEventType()).isEqualTo("OrderPaid");
        assertThat(entry.getStatus()).isEqualTo(OutboxStatus.PENDING.name());

        String group = messaging.getNotificationConsumerGroup();
        assertThat(consumed.countByGroupAndEventId(group, eventId)).isZero();
        assertThat(relay.relaySingle(entry, Instant.now())).isTrue();
        assertThat(relay.relaySingle(entry, Instant.now())).isTrue();
        assertThat(outbox.findByEventId(eventId).getStatus()).isEqualTo(OutboxStatus.SENT.name());

        var consumer = consumers.getConsumer(group);
        String requestNo = NotificationService.buildRequestNo(MockNotificationChannel.CHANNEL_NAME, eventId);
        Instant deadline = Instant.now().plusSeconds(25);
        while (Instant.now().isBefore(deadline)
                && consumed.countByGroupAndEventId(group, eventId) == 0) {
            consumer.pollOnce(16);
        }
        assertThat(consumed.countByGroupAndEventId(group, eventId)).isEqualTo(1);

        // Give the second broker message an opportunity to be handled as well.
        for (int i = 0; i < 3; i++) {
            consumer.pollOnce(16);
        }
        assertThat(channel.countSuccessfulSendsForRequestNo(requestNo)).isEqualTo(1);
    }
}
