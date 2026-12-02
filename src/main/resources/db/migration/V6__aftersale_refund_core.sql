ALTER TABLE trade_order
    ADD COLUMN active_aftersale_no VARCHAR(64) NULL AFTER completed_at,
    ADD COLUMN refund_status VARCHAR(32) NOT NULL DEFAULT 'NONE' AFTER active_aftersale_no,
    ADD COLUMN refunded_amount BIGINT NOT NULL DEFAULT 0 AFTER refund_status,
    ADD COLUMN refunded_at DATETIME(3) NULL AFTER refunded_amount,
    ADD UNIQUE KEY uk_trade_order_active_aftersale (active_aftersale_no),
    ADD CONSTRAINT chk_trade_order_refunded_range CHECK (refunded_amount >= 0 AND refunded_amount <= pay_amount);

ALTER TABLE inventory_ledger
    MODIFY COLUMN action_type VARCHAR(32) NOT NULL;

CREATE TABLE refund_record (
    id BIGINT NOT NULL AUTO_INCREMENT,
    refund_no VARCHAR(64) NOT NULL,
    aftersale_no VARCHAR(64) NOT NULL,
    order_no VARCHAR(64) NOT NULL,
    payment_no VARCHAR(64) NOT NULL,
    user_id BIGINT NOT NULL,
    channel VARCHAR(32) NOT NULL,
    amount BIGINT NOT NULL,
    currency CHAR(3) NOT NULL DEFAULT 'CNY',
    status VARCHAR(32) NOT NULL,
    failure_reason VARCHAR(512) NULL,
    refunded_at DATETIME(3) NULL,
    created_at DATETIME(3) NOT NULL,
    updated_at DATETIME(3) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_refund_record_no (refund_no),
    UNIQUE KEY uk_refund_record_aftersale_no (aftersale_no),
    KEY idx_refund_record_order_no (order_no),
    KEY idx_refund_record_user_created (user_id, created_at),
    CONSTRAINT chk_refund_record_amount_pos CHECK (amount > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
