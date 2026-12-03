package com.shangcheng.mall.payment;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import static org.assertj.core.api.Assertions.assertThat;

@EnabledIfEnvironmentVariable(named = "MALL_SC014_UPGRADE_DB_URL", matches = ".+")
class V8ToV9MigrationUpgradeTest {

    @Test
    void upgradesFromV8WithLegacyMockPaymentAndRefundThroughReleaseSchema() throws Exception {
        String url = System.getenv("MALL_SC014_UPGRADE_DB_URL");
        String user = System.getenv().getOrDefault("MALL_DB_USERNAME", "mall");
        String password = System.getenv("MALL_DB_PASSWORD");

        try (Connection conn = DriverManager.getConnection(url, user, password)) {
            assertThat(conn.getCatalog()).endsWith("_upgrade_test");
        }

        Flyway flywayV8 = Flyway.configure()
                .dataSource(url, user, password)
                .locations("classpath:db/migration")
                .target("8")
                .cleanDisabled(false)
                .load();
        flywayV8.clean();
        flywayV8.migrate();

        try (Connection conn = DriverManager.getConnection(url, user, password);
             Statement st = conn.createStatement()) {
            st.executeUpdate("""
                    INSERT INTO payment_record
                    (payment_no, order_no, user_id, channel, amount, currency, status, paid_at, created_at)
                    VALUES
                    ('PAY-V8-LEGACY-001', 'ORD-V8-LEGACY-001', 9001, 'MOCK', 10000, 'CNY', 'SUCCEEDED',
                     '2026-12-03 01:00:00.000', '2026-12-03 01:00:00.000')
                    """);
            st.executeUpdate("""
                    INSERT INTO refund_record
                    (refund_no, aftersale_no, order_no, payment_no, user_id, channel, amount, currency, status,
                     refunded_at, created_at, updated_at)
                    VALUES
                    ('RFD-V8-LEGACY-001', 'AS-V8-LEGACY-001', 'ORD-V8-LEGACY-001', 'PAY-V8-LEGACY-001',
                     9001, 'MOCK', 10000, 'CNY', 'SUCCEEDED',
                     '2026-12-03 02:00:00.000', '2026-12-03 02:00:00.000', '2026-12-03 02:00:00.000')
                    """);
        }

        Flyway flywayV9 = Flyway.configure()
                .dataSource(url, user, password)
                .locations("classpath:db/migration")
                .target("9")
                .load();
        var result = flywayV9.migrate();
        assertThat(result.migrationsExecuted).isEqualTo(1);

        try (Connection conn = DriverManager.getConnection(url, user, password);
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT channel, merchant_id, product_code, channel_trade_no FROM payment_record WHERE payment_no = ?")) {
            ps.setString(1, "PAY-V8-LEGACY-001");
            try (ResultSet rs = ps.executeQuery()) {
                assertThat(rs.next()).isTrue();
                assertThat(rs.getString("channel")).isEqualTo("MOCK");
                assertThat(rs.getString("merchant_id")).isEqualTo("MOCK_MERCHANT");
                assertThat(rs.getString("product_code")).isEqualTo("MOCK");
                assertThat(rs.getString("channel_trade_no")).isNull();
            }
        }

        try (Connection conn = DriverManager.getConnection(url, user, password);
             Statement st = conn.createStatement()) {
            st.executeUpdate("""
                    INSERT INTO payment_callback_event
                    (channel, merchant_id, callback_event_id, biz_type, biz_no, channel_trade_no, status, processed_at)
                    VALUES
                    ('TEST_PAY', 'MCH_TEST_001', 'cb-v9-001', 'PAYMENT', 'PAY-V9-001', 'CH_TX_001', 'PROCESSED',
                     '2026-12-03 03:00:00.000')
                    """);
            st.executeUpdate("""
                    INSERT INTO payment_exception_record
                    (biz_type, order_no, biz_no, channel, merchant_id, reason_code, status, created_at, updated_at)
                    VALUES
                    ('PAYMENT', 'ORD-V9-001', 'PAY-V9-001', 'TEST_PAY', 'MCH_TEST_001', 'PAID_AFTER_CLOSED', 'OPEN',
                     '2026-12-03 03:00:00.000', '2026-12-03 03:00:00.000')
                    """);
            try (ResultSet rs = st.executeQuery(
                    "SELECT status FROM payment_exception_record WHERE order_no = 'ORD-V9-001'")) {
                assertThat(rs.next()).isTrue();
                assertThat(rs.getString("status")).isEqualTo("OPEN");
            }
        }

        Flyway releaseFlyway = Flyway.configure()
                .dataSource(url, user, password)
                .locations("classpath:db/migration")
                .target("11")
                .load();
        assertThat(releaseFlyway.migrate().migrationsExecuted).isEqualTo(2);
        releaseFlyway.validate();
        try (Connection conn = DriverManager.getConnection(url, user, password);
             Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery("""
                     SELECT p.channel, p.merchant_id, r.amount,
                            (SELECT COUNT(*) FROM reconciliation_batch) AS batches,
                            (SELECT COUNT(*) FROM admin_audit_log) AS audit_rows
                     FROM payment_record p JOIN refund_record r ON r.payment_no = p.payment_no
                     WHERE p.payment_no = 'PAY-V8-LEGACY-001'
                     """)) {
            assertThat(rs.next()).isTrue();
            assertThat(rs.getString("channel")).isEqualTo("MOCK");
            assertThat(rs.getString("merchant_id")).isEqualTo("MOCK_MERCHANT");
            assertThat(rs.getLong("amount")).isEqualTo(10000L);
            assertThat(rs.getInt("batches")).isZero();
            assertThat(rs.getInt("audit_rows")).isZero();
        }
    }
}
