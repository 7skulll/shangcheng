package com.shangcheng.mall.reconciliation;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@EnabledIfEnvironmentVariable(named = "MALL_SC016_UPGRADE_DB_URL", matches = ".+")
class V9ToV10MigrationUpgradeTest {

    @Test
    void upgradesFromV9ToV10CleanlyAndEnforcesReconciliationConstraints() throws Exception {
        String url = System.getenv("MALL_SC016_UPGRADE_DB_URL");
        String user = System.getenv().getOrDefault("MALL_DB_USERNAME", "mall");
        String password = System.getenv("MALL_DB_PASSWORD");

        try (Connection conn = DriverManager.getConnection(url, user, password)) {
            assertThat(conn.getCatalog()).endsWith("_upgrade_test");
        }

        Flyway flywayV9 = Flyway.configure()
                .dataSource(url, user, password)
                .locations("classpath:db/migration")
                .target("9")
                .cleanDisabled(false)
                .load();
        flywayV9.clean();
        flywayV9.migrate();

        try (Connection conn = DriverManager.getConnection(url, user, password);
             Statement st = conn.createStatement()) {
            st.executeUpdate("""
                    INSERT INTO payment_record
                    (payment_no, order_no, user_id, channel, merchant_id, product_code, channel_trade_no,
                     amount, currency, status, paid_at, created_at, updated_at)
                    VALUES
                    ('PAY-V9-UPG-001', 'ORD-V9-UPG-001', 9001, 'TEST_PAY', 'MCH_TEST_001', 'TEST_WEB', 'CH_TX_V9_001',
                     10000, 'CNY', 'SUCCEEDED', '2026-12-03 10:00:00.000',
                     '2026-12-03 10:00:00.000', '2026-12-03 10:00:00.000')
                    """);
        }

        Flyway flywayV10 = Flyway.configure()
                .dataSource(url, user, password)
                .locations("classpath:db/migration")
                .target("10")
                .load();
        var result = flywayV10.migrate();
        assertThat(result.migrationsExecuted).isEqualTo(1);

        try (Connection conn = DriverManager.getConnection(url, user, password);
             Statement st = conn.createStatement()) {
            st.executeUpdate("""
                    INSERT INTO reconciliation_batch
                    (batch_no, channel, merchant_id, bill_date, currency, status, window_grace_minutes,
                     total_bill_records, total_local_records, matched_count, discrepancy_count, run_count,
                     started_at, created_at, updated_at)
                    VALUES
                    ('RCN-V10-001', 'TEST_PAY', 'MCH_TEST_001', '2026-12-03', 'CNY', 'COMPLETED', 30,
                     1, 1, 1, 0, 1, '2026-12-03 12:00:00.000', '2026-12-03 12:00:00.000', '2026-12-03 12:00:00.000')
                    """);

            // Duplicate scope (channel, merchant_id, bill_date, currency) must fail unique constraint
            assertThatThrownBy(() -> st.executeUpdate("""
                    INSERT INTO reconciliation_batch
                    (batch_no, channel, merchant_id, bill_date, currency, status, window_grace_minutes,
                     total_bill_records, total_local_records, matched_count, discrepancy_count, run_count,
                     started_at, created_at, updated_at)
                    VALUES
                    ('RCN-V10-002', 'TEST_PAY', 'MCH_TEST_001', '2026-12-03', 'CNY', 'COMPLETED', 30,
                     1, 1, 1, 0, 1, '2026-12-03 12:05:00.000', '2026-12-03 12:05:00.000', '2026-12-03 12:05:00.000')
                    """))
                    .isInstanceOf(SQLException.class);

            long batchId;
            try (ResultSet rs = st.executeQuery("SELECT id FROM reconciliation_batch WHERE batch_no = 'RCN-V10-001'")) {
                assertThat(rs.next()).isTrue();
                batchId = rs.getLong("id");
            }

            st.executeUpdate("""
                    INSERT INTO reconciliation_discrepancy
                    (discrepancy_no, batch_id, channel, merchant_id, bill_date, currency, biz_type,
                     discrepancy_type, dedup_key, local_biz_no, status, version, created_at, updated_at)
                    VALUES
                    ('DSC-V10-001', %d, 'TEST_PAY', 'MCH_TEST_001', '2026-12-03', 'CNY', 'PAYMENT',
                     'STATUS_LAG', 'PAYMENT:PAY-V9-UPG-001:STATUS_LAG', 'PAY-V9-UPG-001', 'OPEN', 0,
                     '2026-12-03 12:00:00.000', '2026-12-03 12:00:00.000')
                    """.formatted(batchId));

            // Duplicate (batch_id, dedup_key) must fail unique constraint
            assertThatThrownBy(() -> st.executeUpdate("""
                    INSERT INTO reconciliation_discrepancy
                    (discrepancy_no, batch_id, channel, merchant_id, bill_date, currency, biz_type,
                     discrepancy_type, dedup_key, local_biz_no, status, version, created_at, updated_at)
                    VALUES
                    ('DSC-V10-002', %d, 'TEST_PAY', 'MCH_TEST_001', '2026-12-03', 'CNY', 'PAYMENT',
                     'STATUS_LAG', 'PAYMENT:PAY-V9-UPG-001:STATUS_LAG', 'PAY-V9-UPG-001', 'OPEN', 0,
                     '2026-12-03 12:01:00.000', '2026-12-03 12:01:00.000')
                    """.formatted(batchId)))
                    .isInstanceOf(SQLException.class);
        }
    }
}
