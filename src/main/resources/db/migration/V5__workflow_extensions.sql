ALTER TABLE ticket_order
    ADD COLUMN escalated BOOLEAN NOT NULL DEFAULT FALSE AFTER urge_count,
    ADD KEY idx_ticket_updated (updated_at),
    ADD KEY idx_ticket_pool (status, priority, created_at);

ALTER TABLE sys_attachment
    ADD COLUMN ocr_status VARCHAR(16) NOT NULL DEFAULT 'NO_TEXT' AFTER ocr_text;

ALTER TABLE kb_article_version
    ADD COLUMN source_ticket_id BIGINT NULL AFTER reviewer_id,
    ADD KEY idx_kb_version_source (source_ticket_id, review_status),
    ADD CONSTRAINT fk_kb_version_ticket FOREIGN KEY (source_ticket_id) REFERENCES ticket_order(id);

CREATE TABLE ai_action_token (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    deleted BOOLEAN NOT NULL DEFAULT FALSE,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    token_hash CHAR(64) NOT NULL UNIQUE,
    user_id BIGINT NOT NULL,
    conversation_id VARCHAR(36),
    action_type VARCHAR(32) NOT NULL,
    payload_json JSON NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    expires_at DATETIME(6) NOT NULL,
    consumed_at DATETIME(6),
    KEY idx_action_user (user_id, status, expires_at),
    KEY idx_action_conversation (conversation_id),
    FOREIGN KEY (user_id) REFERENCES sys_user(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE idempotency_record (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    deleted BOOLEAN NOT NULL DEFAULT FALSE,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    user_id BIGINT NOT NULL,
    channel VARCHAR(16) NOT NULL,
    action_name VARCHAR(64) NOT NULL,
    idempotency_key VARCHAR(128) NOT NULL,
    result_json JSON NOT NULL,
    UNIQUE KEY uk_idempotency (user_id, action_name, idempotency_key),
    FOREIGN KEY (user_id) REFERENCES sys_user(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE sys_setting (
    setting_key VARCHAR(80) PRIMARY KEY,
    setting_value VARCHAR(500) NOT NULL,
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

INSERT INTO sys_setting (setting_key, setting_value)
VALUES ('auto_assign_enabled', 'true');
