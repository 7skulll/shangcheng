package com.shangcheng.mall.coupon;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import static org.assertj.core.api.Assertions.assertThat;

@EnabledIfEnvironmentVariable(named = "MALL_UPGRADE_DB_URL", matches = ".+")
class V3ToV5MigrationUpgradeTest {

    @Test
    void upgradesFromV3WithLegacyOrdersToV5Cleanly() throws Exception {
        String url = System.getenv("MALL_UPGRADE_DB_URL");
        String user = System.getenv().getOrDefault("MALL_DB_USERNAME", "mall");
        String password = System.getenv("MALL_DB_PASSWORD");

        try (Connection conn = DriverManager.getConnection(url, user, password)) {
            assertThat(conn.getCatalog()).isEqualTo("mall_sc005_upgrade_test");
        }

        // Clean the dedicated upgrade schema and migrate only up to V3.
        Flyway flywayV3 = Flyway.configure()
                .dataSource(url, user, password)
                .locations("classpath:db/migration")
                .target("3")
                .cleanDisabled(false)
                .load();
        flywayV3.clean();
        flywayV3.migrate();

        // Insert a legacy V3 order row (before V5 columns exist)
        try (Connection conn = DriverManager.getConnection(url, user, password);
             Statement st = conn.createStatement()) {
            st.executeUpdate("""
                    INSERT INTO trade_order
                    (order_no, user_id, idempotency_key, request_hash, status, currency,
                     total_amount, pay_amount, expire_at, created_at, updated_at)
                    VALUES
                    ('ORD-V3-LEGACY-001', 1001, 'v3-idem-1', REPEAT('a', 64), 'PENDING_PAYMENT', 'CNY',
                     10000, 10000, '2099-01-01 00:00:00.000', '2026-12-02 08:00:00.000', '2026-12-02 08:00:00.000')
                    """);
        }

        // Upgrade from V3 -> V5
        Flyway flywayLatest = Flyway.configure()
                .dataSource(url, user, password)
                .locations("classpath:db/migration")
                .load();
        flywayLatest.migrate();

        // Verify legacy V3 order reads discount_amount = 0, nullable snapshot fields,
        try (Connection conn = DriverManager.getConnection(url, user, password);
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT status, total_amount, coupon_id, discount_amount, pay_amount, receiver_address "
                             + "FROM trade_order WHERE order_no = ?")) {
            ps.setString(1, "ORD-V3-LEGACY-001");
            try (ResultSet rs = ps.executeQuery()) {
                assertThat(rs.next()).isTrue();
                assertThat(rs.getString("status")).isEqualTo("PENDING_PAYMENT");
                assertThat(rs.getLong("total_amount")).isEqualTo(10000L);
                assertThat(rs.getObject("coupon_id")).isNull();
                assertThat(rs.getLong("discount_amount")).isZero();
                assertThat(rs.getLong("pay_amount")).isEqualTo(10000L);
                assertThat(rs.getString("receiver_address")).isNull();
            }
        }
    }
}
