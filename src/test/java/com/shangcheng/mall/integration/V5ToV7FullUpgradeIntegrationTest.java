package com.shangcheng.mall.integration;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import static org.assertj.core.api.Assertions.assertThat;

@EnabledIfEnvironmentVariable(named = "MALL_SC010_UPGRADE_DB_URL", matches = ".+")
class V5ToV7FullUpgradeIntegrationTest {

    @Test
    void upgradesFromV5WithLegacyPaidOrderThroughV6AndV7Cleanly() throws Exception {
        String url = System.getenv("MALL_SC010_UPGRADE_DB_URL");
        String user = System.getenv().getOrDefault("MALL_DB_USERNAME", "mall");
        String password = System.getenv("MALL_DB_PASSWORD");

        try (Connection conn = DriverManager.getConnection(url, user, password)) {
            assertThat(conn.getCatalog()).isEqualTo("mall_sc010_upgrade_test");
        }

        Flyway flywayV5 = Flyway.configure()
                .dataSource(url, user, password)
                .locations("classpath:db/migration")
                .target("5")
                .cleanDisabled(false)
                .load();
        flywayV5.clean();
        flywayV5.migrate();

        try (Connection conn = DriverManager.getConnection(url, user, password);
             Statement st = conn.createStatement()) {
            st.executeUpdate("""
                    INSERT INTO trade_order
                    (order_no, user_id, idempotency_key, request_hash, status, currency,
                     total_amount, discount_amount, pay_amount, expire_at, paid_at, created_at, updated_at)
                    VALUES
                    ('ORD-V5-TO-V7-001', 3001, 'v5-v7-idem-1', REPEAT('c', 64), 'PAID', 'CNY',
                     20000, 2000, 18000, '2099-01-01 00:00:00.000', '2026-12-02 08:05:00.000',
                     '2026-12-02 08:00:00.000', '2026-12-02 08:05:00.000')
                    """);
            st.executeUpdate("""
                    INSERT INTO payment_record
                    (payment_no, order_no, user_id, channel, amount, currency, status, paid_at, created_at)
                    VALUES
                    ('PAY-V5-TO-V7-001', 'ORD-V5-TO-V7-001', 3001, 'MOCK', 18000, 'CNY', 'SUCCEEDED',
                     '2026-12-02 08:05:00.000', '2026-12-02 08:05:00.000')
                    """);
        }

        Flyway flywayV7 = Flyway.configure()
                .dataSource(url, user, password)
                .locations("classpath:db/migration")
                .target("7")
                .load();
        var result = flywayV7.migrate();
        assertThat(result.migrationsExecuted).isEqualTo(2); // V6 and V7

        try (Connection conn = DriverManager.getConnection(url, user, password);
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT status, refund_status, refunded_amount, active_aftersale_no "
                             + "FROM trade_order WHERE order_no = ?")) {
            ps.setString(1, "ORD-V5-TO-V7-001");
            try (ResultSet rs = ps.executeQuery()) {
                assertThat(rs.next()).isTrue();
                assertThat(rs.getString("status")).isEqualTo("PAID");
                assertThat(rs.getString("refund_status")).isEqualTo("NONE");
                assertThat(rs.getLong("refunded_amount")).isZero();
                assertThat(rs.getString("active_aftersale_no")).isNull();
            }
        }

        // Verify V7 tables exist and generated column works for legacy order
        try (Connection conn = DriverManager.getConnection(url, user, password);
             Statement st = conn.createStatement()) {
            st.executeUpdate("""
                    INSERT INTO aftersale_ticket
                    (aftersale_no, order_no, user_id, type, status, refund_amount, currency, payment_no, created_at, updated_at)
                    VALUES
                    ('AS-V5-UPGRADE-001', 'ORD-V5-TO-V7-001', 3001, 'REFUND_ONLY', 'REQUESTED', 18000, 'CNY',
                     'PAY-V5-TO-V7-001', '2026-12-02 09:00:00.000', '2026-12-02 09:00:00.000')
                    """);
            try (ResultSet rs = st.executeQuery(
                    "SELECT active_order_no FROM aftersale_ticket WHERE aftersale_no = 'AS-V5-UPGRADE-001'")) {
                assertThat(rs.next()).isTrue();
                assertThat(rs.getString("active_order_no")).isEqualTo("ORD-V5-TO-V7-001");
            }
        }
    }
}
