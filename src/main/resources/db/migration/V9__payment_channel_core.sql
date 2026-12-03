ALTER TABLE payment_record
    MODIFY COLUMN paid_at DATETIME(3) NULL,
    ADD COLUMN merchant_id VARCHAR(64) NOT NULL DEFAULT 'MOCK_MERCHANT' AFTER channel,
    ADD COLUMN product_code VARCHAR(32) NOT NULL DEFAULT 'MOCK' AFTER merchant_id,
    ADD COLUMN channel_trade_no VARCHAR(128) NULL AFTER product_code,
    ADD COLUMN pay_url VARCHAR(1024) NULL AFTER channel_trade_no,
    ADD COLUMN failure_reason VARCHAR(512) NULL AFTER status,
    ADD COLUMN next_verify_at DATETIME(3) NULL AFTER paid_at,
    ADD COLUMN closed_at DATETIME(3) NULL AFTER next_verify_at,
    ADD COLUMN updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) AFTER created_at,
    ADD UNIQUE KEY uk_payment_channel_trade_no (channel, merchant_id, channel_trade_no),
    ADD KEY idx_payment_status_next_verify (status, next_verify_at);

ALTER TABLE refund_record
    ADD COLUMN merchant_id VARCHAR(64) NOT NULL DEFAULT 'MOCK_MERCHANT' AFTER channel,
    ADD COLUMN channel_refund_no VARCHAR(128) NULL AFTER merchant_id,
    ADD COLUMN next_verify_at DATETIME(3) NULL AFTER failure_reason,
    ADD UNIQUE KEY uk_refund_channel_refund_no (channel, merchant_id, channel_refund_no),
    ADD KEY idx_refund_status_next_verify (status, next_verify_at);

CREATE TABLE payment_callback_event (
    id BIGINT NOT NULL AUTO_INCREMENT,
    channel VARCHAR(32) NOT NULL,
    merchant_id VARCHAR(64) NOT NULL,
    callback_event_id VARCHAR(128) NOT NULL,
    biz_type VARCHAR(16) NOT NULL,
    biz_no VARCHAR(64) NOT NULL,
    channel_trade_no VARCHAR(128) NULL,
    status VARCHAR(32) NOT NULL,
    processed_at DATETIME(3) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_payment_callback_dedup (channel, merchant_id, callback_event_id),
    KEY idx_payment_callback_biz (biz_type, biz_no)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE payment_exception_record (
    id BIGINT NOT NULL AUTO_INCREMENT,
    biz_type VARCHAR(16) NOT NULL,
    order_no VARCHAR(64) NOT NULL,
    biz_no VARCHAR(64) NOT NULL,
    channel VARCHAR(32) NOT NULL,
    merchant_id VARCHAR(64) NOT NULL,
    channel_trade_no VARCHAR(128) NULL,
    reason_code VARCHAR(64) NOT NULL,
    detail VARCHAR(512) NULL,
    status VARCHAR(32) NOT NULL,
    next_verify_at DATETIME(3) NULL,
    created_at DATETIME(3) NOT NULL,
    updated_at DATETIME(3) NOT NULL,
    PRIMARY KEY (id),
    KEY idx_payment_exception_status (status, id),
    KEY idx_payment_exception_order (order_no)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
