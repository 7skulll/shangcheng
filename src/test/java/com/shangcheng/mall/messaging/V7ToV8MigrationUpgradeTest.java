package com.shangcheng.mall.messaging;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import static org.assertj.core.api.Assertions.assertThat;

@EnabledIfEnvironmentVariable(named = "MALL_SC011_UPGRADE_DB_URL", matches = ".+")
class V7ToV8MigrationUpgradeTest {

    @Test
    void upgradesFromV7WithLegacyOutboxRowToV8Cleanly() throws Exception {
        String url = System.getenv("MALL_SC011_UPGRADE_DB_URL");
        String user = System.getenv().getOrDefault("MALL_DB_USERNAME", "mall");
        String password = System.getenv("MALL_DB_PASSWORD");

        try (Connection conn = DriverManager.getConnection(url, user, password)) {
            assertThat(conn.getCatalog()).isEqualTo("mall_sc011_upgrade_test");
        }

        Flyway flywayV7 = Flyway.configure()
                .dataSource(url, user, password)
                .locations("classpath:db/migration")
                .target("7")
                .cleanDisabled(false)
                .load();
        flywayV7.clean();
        flywayV7.migrate();

        try (Connection conn = DriverManager.getConnection(url, user, password);
             Statement st = conn.createStatement()) {
            st.executeUpdate("""
                    INSERT INTO outbox_event
                    (event_id, event_type, aggregate_id, payload, occurred_at, deliver_at, status,
                     retry_count, next_retry_at, created_at, updated_at)
                    VALUES
                    ('evt-v7-legacy-001', 'OrderExpiryRequested', 'ORD-V7-001', '{}',
                     '2026-12-02 08:00:00.000', '2026-12-02 08:15:00.000', 'SENT',
                     0, '2026-12-02 08:00:00.000', '2026-12-02 08:00:00.000', '2026-12-02 08:00:00.000')
                    """);
        }

        Flyway flywayV8 = Flyway.configure()
                .dataSource(url, user, password)
                .locations("classpath:db/migration")
                .target("8")
                .load();
        var result = flywayV8.migrate();
        assertThat(result.migrationsExecuted).isEqualTo(1);

        try (Connection conn = DriverManager.getConnection(url, user, password);
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT topic, message_type FROM outbox_event WHERE event_id = ?")) {
            ps.setString(1, "evt-v7-legacy-001");
            try (ResultSet rs = ps.executeQuery()) {
                assertThat(rs.next()).isTrue();
                assertThat(rs.getString("topic")).isEqualTo("mall_order_expiry_delay");
                assertThat(rs.getString("message_type")).isEqualTo("DELAY");
            }
        }

        try (Connection conn = DriverManager.getConnection(url, user, password);
             Statement st = conn.createStatement()) {
            st.executeUpdate("""
                    INSERT INTO points_account (user_id, balance, total_earned, total_deducted, created_at, updated_at)
                    VALUES (8001, 50, 50, 0, '2026-12-02 09:00:00.000', '2026-12-02 09:00:00.000')
                    """);
            st.executeUpdate("""
                    INSERT INTO notification_log
                    (request_no, event_id, event_type, order_no, user_id, channel, status, attempt_count, payload, created_at, updated_at)
                    VALUES
                    ('NTF:MOCK_SMS:evt-v8-001', 'evt-v8-001', 'OrderPaid', 'ORD-V8-001', 8001, 'MOCK_SMS', 'SUCCEEDED', 1, '{}',
                     '2026-12-02 09:00:00.000', '2026-12-02 09:00:00.000')
                    """);
            st.executeUpdate("""
                    INSERT INTO mq_dead_letter_event
                    (event_id, event_type, consumer_group, topic, aggregate_id, payload, failure_count, status, replay_count, created_at, updated_at)
                    VALUES
                    ('evt-v8-dlq-001', 'OrderPaid', 'mall_notification_group', 'mall_trade_events', 'ORD-V8-001', '{}', 3, 'OPEN', 0,
                     '2026-12-02 09:00:00.000', '2026-12-02 09:00:00.000')
                    """);
            try (ResultSet rs = st.executeQuery("SELECT balance FROM points_account WHERE user_id = 8001")) {
                assertThat(rs.next()).isTrue();
                assertThat(rs.getLong("balance")).isEqualTo(50L);
            }
        }
    }
}
