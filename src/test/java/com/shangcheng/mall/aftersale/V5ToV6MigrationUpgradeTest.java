package com.shangcheng.mall.aftersale;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import static org.assertj.core.api.Assertions.assertThat;

@EnabledIfEnvironmentVariable(named = "MALL_SC008_UPGRADE_DB_URL", matches = ".+")
class V5ToV6MigrationUpgradeTest {

    @Test
    void upgradesFromV5WithExistingOrdersToV6Cleanly() throws Exception {
        String url = System.getenv("MALL_SC008_UPGRADE_DB_URL");
        String user = System.getenv().getOrDefault("MALL_DB_USERNAME", "mall");
        String password = System.getenv("MALL_DB_PASSWORD");

        try (Connection conn = DriverManager.getConnection(url, user, password)) {
            assertThat(conn.getCatalog()).isEqualTo("mall_sc008_upgrade_test");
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
                    ('ORD-V5-LEGACY-001', 2001, 'v5-idem-1', REPEAT('b', 64), 'PAID', 'CNY',
                     15000, 1000, 14000, '2099-01-01 00:00:00.000', '2026-12-02 08:05:00.000',
                     '2026-12-02 08:00:00.000', '2026-12-02 08:05:00.000')
                    """);
        }

        Flyway flywayLatest = Flyway.configure()
                .dataSource(url, user, password)
                .locations("classpath:db/migration")
                .load();
        flywayLatest.migrate();

        try (Connection conn = DriverManager.getConnection(url, user, password);
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT active_aftersale_no, refund_status, refunded_amount, refunded_at "
                             + "FROM trade_order WHERE order_no = ?")) {
            ps.setString(1, "ORD-V5-LEGACY-001");
            try (ResultSet rs = ps.executeQuery()) {
                assertThat(rs.next()).isTrue();
                assertThat(rs.getString("active_aftersale_no")).isNull();
                assertThat(rs.getString("refund_status")).isEqualTo("NONE");
                assertThat(rs.getLong("refunded_amount")).isZero();
                assertThat(rs.getTimestamp("refunded_at")).isNull();
            }
        }
    }
}
