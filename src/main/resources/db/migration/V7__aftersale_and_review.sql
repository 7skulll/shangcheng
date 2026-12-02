CREATE TABLE aftersale_ticket (
    id BIGINT NOT NULL AUTO_INCREMENT,
    aftersale_no VARCHAR(64) NOT NULL,
    order_no VARCHAR(64) NOT NULL,
    user_id BIGINT NOT NULL,
    type VARCHAR(32) NOT NULL,
    status VARCHAR(32) NOT NULL,
    reason VARCHAR(512) NULL,
    refund_amount BIGINT NOT NULL DEFAULT 0,
    currency CHAR(3) NOT NULL DEFAULT 'CNY',
    payment_no VARCHAR(64) NULL,
    refund_no VARCHAR(64) NULL,
    refund_failure_reason VARCHAR(512) NULL,
    reviewed_by BIGINT NULL,
    reviewed_at DATETIME(3) NULL,
    review_note VARCHAR(512) NULL,
    refunded_at DATETIME(3) NULL,
    active_order_no VARCHAR(64) GENERATED ALWAYS AS (
        CASE WHEN status IN ('REQUESTED', 'RETURN_PENDING', 'REFUND_PENDING') THEN order_no ELSE NULL END
    ) STORED,
    created_at DATETIME(3) NOT NULL,
    updated_at DATETIME(3) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_aftersale_ticket_no (aftersale_no),
    UNIQUE KEY uk_aftersale_ticket_active_order (active_order_no),
    KEY idx_aftersale_ticket_user_created (user_id, created_at),
    KEY idx_aftersale_ticket_status_created (status, created_at),
    KEY idx_aftersale_ticket_order_no (order_no),
    CONSTRAINT chk_aftersale_ticket_refund_amount_non_neg CHECK (refund_amount >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE aftersale_return_shipment (
    id BIGINT NOT NULL AUTO_INCREMENT,
    aftersale_no VARCHAR(64) NOT NULL,
    carrier VARCHAR(64) NOT NULL,
    tracking_no VARCHAR(64) NOT NULL,
    submitted_by BIGINT NOT NULL,
    submitted_at DATETIME(3) NOT NULL,
    created_at DATETIME(3) NOT NULL,
    updated_at DATETIME(3) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_aftersale_return_shipment_no (aftersale_no),
    KEY idx_aftersale_return_shipment_tracking (carrier, tracking_no)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE aftersale_return_acceptance (
    id BIGINT NOT NULL AUTO_INCREMENT,
    aftersale_no VARCHAR(64) NOT NULL,
    accepted_by BIGINT NOT NULL,
    accepted_at DATETIME(3) NOT NULL,
    remark VARCHAR(512) NULL,
    created_at DATETIME(3) NOT NULL,
    updated_at DATETIME(3) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_aftersale_return_acceptance_no (aftersale_no)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE order_item_review (
    id BIGINT NOT NULL AUTO_INCREMENT,
    order_item_id BIGINT NOT NULL,
    order_no VARCHAR(64) NOT NULL,
    user_id BIGINT NOT NULL,
    sku_id BIGINT NOT NULL,
    rating TINYINT NOT NULL,
    content VARCHAR(500) NULL,
    created_at DATETIME(3) NOT NULL,
    updated_at DATETIME(3) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_order_item_review_item (order_item_id),
    KEY idx_order_item_review_sku_created (sku_id, created_at, id),
    CONSTRAINT chk_order_item_review_rating CHECK (rating BETWEEN 1 AND 5)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
