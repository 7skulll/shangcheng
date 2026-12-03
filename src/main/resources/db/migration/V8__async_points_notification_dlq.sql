ALTER TABLE outbox_event
    ADD COLUMN topic VARCHAR(128) NOT NULL DEFAULT 'mall_order_expiry_delay' AFTER aggregate_id,
    ADD COLUMN message_type VARCHAR(32) NOT NULL DEFAULT 'DELAY' AFTER topic;

CREATE TABLE points_account (
    id BIGINT NOT NULL AUTO_INCREMENT,
    user_id BIGINT NOT NULL,
    balance BIGINT NOT NULL DEFAULT 0,
    total_earned BIGINT NOT NULL DEFAULT 0,
    total_deducted BIGINT NOT NULL DEFAULT 0,
    created_at DATETIME(3) NOT NULL,
    updated_at DATETIME(3) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_points_account_user (user_id),
    CONSTRAINT chk_points_account_balance_non_negative CHECK (balance >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE points_ledger (
    id BIGINT NOT NULL AUTO_INCREMENT,
    user_id BIGINT NOT NULL,
    order_no VARCHAR(64) NOT NULL,
    event_id VARCHAR(64) NOT NULL,
    change_type VARCHAR(32) NOT NULL,
    points_delta BIGINT NOT NULL,
    balance_after BIGINT NOT NULL,
    remark VARCHAR(255) NULL,
    created_at DATETIME(3) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_points_ledger_event_id (event_id),
    UNIQUE KEY uk_points_ledger_order_type (order_no, change_type),
    KEY idx_points_ledger_user_id (user_id, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE notification_log (
    id BIGINT NOT NULL AUTO_INCREMENT,
    request_no VARCHAR(96) NOT NULL,
    event_id VARCHAR(64) NOT NULL,
    event_type VARCHAR(64) NOT NULL,
    order_no VARCHAR(64) NOT NULL,
    user_id BIGINT NOT NULL,
    channel VARCHAR(32) NOT NULL,
    status VARCHAR(32) NOT NULL,
    attempt_count INT NOT NULL DEFAULT 0,
    payload TEXT NOT NULL,
    last_error VARCHAR(512) NULL,
    sent_at DATETIME(3) NULL,
    created_at DATETIME(3) NOT NULL,
    updated_at DATETIME(3) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_notification_request_no (request_no),
    UNIQUE KEY uk_notification_event_channel (event_id, channel),
    KEY idx_notification_order_no (order_no),
    KEY idx_notification_user_id (user_id, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE mq_dead_letter_event (
    id BIGINT NOT NULL AUTO_INCREMENT,
    event_id VARCHAR(64) NOT NULL,
    event_type VARCHAR(64) NOT NULL,
    consumer_group VARCHAR(128) NOT NULL,
    topic VARCHAR(128) NOT NULL,
    aggregate_id VARCHAR(64) NOT NULL,
    payload TEXT NOT NULL,
    failure_count INT NOT NULL DEFAULT 1,
    last_error VARCHAR(512) NULL,
    status VARCHAR(32) NOT NULL,
    replay_count INT NOT NULL DEFAULT 0,
    replayed_at DATETIME(3) NULL,
    created_at DATETIME(3) NOT NULL,
    updated_at DATETIME(3) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_mq_dlq_group_event (consumer_group, event_id),
    KEY idx_mq_dlq_status_id (status, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
