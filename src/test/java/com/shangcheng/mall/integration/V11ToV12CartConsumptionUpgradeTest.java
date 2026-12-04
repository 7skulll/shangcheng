package com.shangcheng.mall.integration;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@EnabledIfEnvironmentVariable(named = "MALL_SC019_UPGRADE_DB_URL", matches = ".+")
class V11ToV12CartConsumptionUpgradeTest {

    @Test
    void backfillsPreviouslyConsumedVersionsAndPreservesHistoricalDuplicateOrders() {
        var dataSource = new DriverManagerDataSource(
                System.getenv("MALL_SC019_UPGRADE_DB_URL"),
                System.getenv().getOrDefault("MALL_DB_USERNAME", "mall"),
                System.getenv("MALL_DB_PASSWORD"));
        var jdbc = new JdbcTemplate(dataSource);
        assertThat(jdbc.queryForObject("SELECT DATABASE()", String.class)).isEqualTo("mall_sc019_upgrade_test");
        var previous = Flyway.configure().dataSource(dataSource).target("11").cleanDisabled(false).load();
        previous.clean();
        previous.migrate();
        jdbc.update("""
                INSERT INTO trade_order (order_no, user_id, idempotency_key, request_hash, status,
                 total_amount, pay_amount, expire_at, created_at, updated_at)
                VALUES
                 ('OLD-001', 10, 'first', REPEAT('a',64), 'PAID', 100, 100, NOW(), NOW(), NOW()),
                 ('OLD-002', 10, 'duplicate', REPEAT('a',64), 'CLOSED', 100, 100, NOW(), NOW(), NOW()),
                 ('OLD-003', 11, 'other-user', REPEAT('b',64), 'PAID', 100, 100, NOW(), NOW(), NOW())
                """);
        jdbc.update("""
                INSERT INTO trade_order_item (order_no, sku_id, product_name, sku_name, unit_price,
                 quantity, line_amount, cart_version, created_at)
                VALUES
                 ('OLD-001', 20, 'Fixture', 'Default', 100, 1, 100, 1, NOW()),
                 ('OLD-002', 20, 'Fixture', 'Default', 100, 1, 100, 1, NOW()),
                 ('OLD-003', 20, 'Fixture', 'Default', 100, 1, 100, 1, NOW())
                """);

        var latest = Flyway.configure().dataSource(dataSource).load();
        assertThat(latest.migrate().migrationsExecuted).isEqualTo(1);
        latest.validate();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM trade_order", Integer.class)).isEqualTo(3);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM trade_order_item", Integer.class)).isEqualTo(3);
        assertThat(jdbc.queryForList(
                "SELECT user_id FROM order_cart_consumption WHERE sku_id = 20 AND cart_version = 1", Long.class))
                .containsExactlyInAnyOrder(10L, 11L);
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO order_cart_consumption (user_id, sku_id, cart_version) VALUES (10, 20, 1)
                """)).isInstanceOf(DuplicateKeyException.class);
    }
}
