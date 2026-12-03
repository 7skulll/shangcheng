CREATE TABLE admin_audit_log (
    id BIGINT NOT NULL AUTO_INCREMENT,
    request_id VARCHAR(64) NOT NULL,
    actor_user_id BIGINT NULL,
    actor_username VARCHAR(64) NULL,
    actor_role VARCHAR(32) NULL,
    http_method VARCHAR(8) NOT NULL,
    request_path VARCHAR(255) NOT NULL,
    path_pattern VARCHAR(255) NULL,
    query_string VARCHAR(512) NULL,
    target_ref VARCHAR(255) NULL,
    outcome VARCHAR(16) NOT NULL,
    http_status INT NOT NULL,
    error_code VARCHAR(64) NULL,
    client_ip VARCHAR(64) NULL,
    user_agent VARCHAR(255) NULL,
    duration_ms BIGINT NOT NULL,
    created_at DATETIME(3) NOT NULL,
    PRIMARY KEY (id),
    KEY idx_admin_audit_created (created_at),
    KEY idx_admin_audit_actor_created (actor_user_id, created_at),
    KEY idx_admin_audit_outcome_created (outcome, created_at),
    CONSTRAINT chk_admin_audit_outcome CHECK (outcome IN ('SUCCESS', 'FAILURE', 'DENIED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE user_identity_link (
    id BIGINT NOT NULL AUTO_INCREMENT,
    issuer VARCHAR(191) NOT NULL,
    external_subject VARCHAR(191) NOT NULL,
    user_id BIGINT NOT NULL,
    created_at DATETIME(3) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_user_identity_subject (issuer, external_subject),
    UNIQUE KEY uk_user_identity_user (issuer, user_id),
    KEY idx_user_identity_user (user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
