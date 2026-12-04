CREATE TABLE order_cart_consumption (
    user_id BIGINT NOT NULL,
    sku_id BIGINT NOT NULL,
    cart_version BIGINT NOT NULL,
    PRIMARY KEY (user_id, sku_id, cart_version)
) ENGINE=InnoDB;

INSERT INTO order_cart_consumption (user_id, sku_id, cart_version)
SELECT DISTINCT o.user_id, i.sku_id, i.cart_version
FROM trade_order_item i
JOIN trade_order o ON o.order_no = i.order_no;
