CREATE TABLE coupon_campaign (
    id BIGINT NOT NULL AUTO_INCREMENT,
    name VARCHAR(128) NOT NULL,
    min_spend_fen BIGINT NOT NULL,
    discount_fen BIGINT NOT NULL,
    total_count INT NOT NULL,
    remaining_count INT NOT NULL,
    claim_start_at DATETIME(3) NOT NULL,
    claim_end_at DATETIME(3) NOT NULL,
    valid_from DATETIME(3) NOT NULL,
    valid_until DATETIME(3) NOT NULL,
    status VARCHAR(32) NOT NULL,
    created_at DATETIME(3) NOT NULL,
    updated_at DATETIME(3) NOT NULL,
    PRIMARY KEY (id),
    KEY idx_coupon_campaign_status_time (status, claim_start_at, claim_end_at),
    CONSTRAINT chk_coupon_campaign_min_spend_non_neg CHECK (min_spend_fen >= 0),
    CONSTRAINT chk_coupon_campaign_discount_pos CHECK (discount_fen > 0),
    CONSTRAINT chk_coupon_campaign_total_pos CHECK (total_count > 0),
    CONSTRAINT chk_coupon_campaign_remaining_range CHECK (remaining_count >= 0 AND remaining_count <= total_count)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE user_coupon (
    id BIGINT NOT NULL AUTO_INCREMENT,
    campaign_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    status VARCHAR(32) NOT NULL,
    min_spend_fen BIGINT NOT NULL,
    discount_fen BIGINT NOT NULL,
    valid_from DATETIME(3) NOT NULL,
    valid_until DATETIME(3) NOT NULL,
    locked_order_no VARCHAR(64) NULL,
    claimed_at DATETIME(3) NOT NULL,
    locked_at DATETIME(3) NULL,
    used_at DATETIME(3) NULL,
    updated_at DATETIME(3) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_user_coupon_campaign_user (campaign_id, user_id),
    KEY idx_user_coupon_user_status (user_id, status, id),
    KEY idx_user_coupon_locked_order (locked_order_no),
    CONSTRAINT chk_user_coupon_min_spend_non_neg CHECK (min_spend_fen >= 0),
    CONSTRAINT chk_user_coupon_discount_pos CHECK (discount_fen > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

ALTER TABLE trade_order
    ADD COLUMN coupon_id BIGINT NULL AFTER total_amount,
    ADD COLUMN discount_amount BIGINT NOT NULL DEFAULT 0 AFTER coupon_id,
    ADD COLUMN shipped_at DATETIME(3) NULL AFTER paid_at,
    ADD COLUMN completed_at DATETIME(3) NULL AFTER shipped_at,
    ADD COLUMN address_id BIGINT NULL AFTER close_reason,
    ADD COLUMN receiver_name VARCHAR(64) NULL AFTER address_id,
    ADD COLUMN receiver_phone VARCHAR(32) NULL AFTER receiver_name,
    ADD COLUMN receiver_address VARCHAR(512) NULL AFTER receiver_phone,
    ADD CONSTRAINT chk_trade_order_discount_non_neg CHECK (discount_amount >= 0);
