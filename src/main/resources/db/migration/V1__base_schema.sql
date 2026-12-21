CREATE TABLE sys_dept (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    deleted BOOLEAN NOT NULL DEFAULT FALSE,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    parent_id BIGINT, dept_name VARCHAR(100) NOT NULL, dept_code VARCHAR(32) NOT NULL UNIQUE,
    FOREIGN KEY (parent_id) REFERENCES sys_dept(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE sys_user (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    deleted BOOLEAN NOT NULL DEFAULT FALSE,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    emp_no VARCHAR(32) NOT NULL UNIQUE, username VARCHAR(64) NOT NULL UNIQUE, password_hash VARCHAR(100) NOT NULL,
    real_name VARCHAR(100) NOT NULL, role VARCHAR(24) NOT NULL, dept_id BIGINT NOT NULL,
    work_status VARCHAR(24) NOT NULL DEFAULT 'OFFLINE', max_load INT NOT NULL DEFAULT 5, skill_tags_json JSON,
    FOREIGN KEY (dept_id) REFERENCES sys_dept(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE sys_mcp_token (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    deleted BOOLEAN NOT NULL DEFAULT FALSE,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    token_hash CHAR(64) NOT NULL UNIQUE, user_id BIGINT NOT NULL, label VARCHAR(100) NOT NULL,
    enabled BOOLEAN NOT NULL DEFAULT TRUE, expires_at DATETIME(6) NOT NULL, last_used_at DATETIME(6),
    FOREIGN KEY (user_id) REFERENCES sys_user(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE asset_device (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    deleted BOOLEAN NOT NULL DEFAULT FALSE,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    asset_no VARCHAR(40) NOT NULL UNIQUE, category VARCHAR(40) NOT NULL, brand VARCHAR(80), model VARCHAR(120),
    sn VARCHAR(80) UNIQUE, owner_user_id BIGINT, dept_id BIGINT NOT NULL, location VARCHAR(160), purchase_date DATE,
    warranty_expire_date DATE, status VARCHAR(24) NOT NULL,
    FOREIGN KEY (owner_user_id) REFERENCES sys_user(id), FOREIGN KEY (dept_id) REFERENCES sys_dept(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE sla_policy (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    deleted BOOLEAN NOT NULL DEFAULT FALSE,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    priority CHAR(2) NOT NULL UNIQUE, response_minutes INT NOT NULL, resolve_minutes INT NOT NULL,
    warning_threshold_pct INT NOT NULL DEFAULT 80, enabled BOOLEAN NOT NULL DEFAULT TRUE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE ticket_order (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    deleted BOOLEAN NOT NULL DEFAULT FALSE,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    ticket_no VARCHAR(40) NOT NULL UNIQUE, title VARCHAR(160) NOT NULL, description TEXT NOT NULL,
    category VARCHAR(40) NOT NULL, priority CHAR(2) NOT NULL, status VARCHAR(32) NOT NULL DEFAULT 'PENDING_ASSIGN',
    requester_id BIGINT NOT NULL, asset_id BIGINT, assignee_id BIGINT, source_channel VARCHAR(24) NOT NULL,
    ai_context_summary TEXT, urge_count INT NOT NULL DEFAULT 0, reopen_count INT NOT NULL DEFAULT 0,
    response_deadline DATETIME(6), resolve_deadline DATETIME(6), first_responded_at DATETIME(6),
    resolved_at DATETIME(6), closed_at DATETIME(6), sla_paused_at DATETIME(6), total_paused_seconds BIGINT NOT NULL DEFAULT 0,
    response_sla_status VARCHAR(16) NOT NULL DEFAULT 'NORMAL', resolve_sla_status VARCHAR(16) NOT NULL DEFAULT 'NORMAL',
    response_sla_met BOOLEAN, resolve_sla_met BOOLEAN, resolution_root_cause TEXT, resolution_steps TEXT,
    version INT NOT NULL DEFAULT 0,
    KEY idx_ticket_sla (status, response_sla_status, resolve_sla_status, resolve_deadline),
    KEY idx_ticket_requester (requester_id, created_at), KEY idx_ticket_assignee (assignee_id, status),
    FOREIGN KEY (requester_id) REFERENCES sys_user(id), FOREIGN KEY (assignee_id) REFERENCES sys_user(id),
    FOREIGN KEY (asset_id) REFERENCES asset_device(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE ticket_timeline (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    deleted BOOLEAN NOT NULL DEFAULT FALSE,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    ticket_id BIGINT NOT NULL, event_type VARCHAR(40) NOT NULL, from_status VARCHAR(32), to_status VARCHAR(32),
    operator_id BIGINT, operator_role VARCHAR(24), content TEXT, extra_json JSON,
    KEY idx_timeline_ticket (ticket_id, created_at), FOREIGN KEY (ticket_id) REFERENCES ticket_order(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE ticket_review (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    deleted BOOLEAN NOT NULL DEFAULT FALSE,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    ticket_id BIGINT NOT NULL UNIQUE, requester_id BIGINT NOT NULL, engineer_id BIGINT,
    overall_score TINYINT NOT NULL CHECK (overall_score BETWEEN 1 AND 5),
    speed_score TINYINT NOT NULL CHECK (speed_score BETWEEN 1 AND 5),
    quality_score TINYINT NOT NULL CHECK (quality_score BETWEEN 1 AND 5), tags_json JSON, comment TEXT,
    FOREIGN KEY (ticket_id) REFERENCES ticket_order(id), FOREIGN KEY (requester_id) REFERENCES sys_user(id),
    FOREIGN KEY (engineer_id) REFERENCES sys_user(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE kb_article (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    deleted BOOLEAN NOT NULL DEFAULT FALSE,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    article_code VARCHAR(40) NOT NULL UNIQUE, title VARCHAR(160) NOT NULL, category VARCHAR(40) NOT NULL,
    symptom_summary TEXT NOT NULL, content_md MEDIUMTEXT NOT NULL, device_models_json JSON, related_codes_json JSON,
    status VARCHAR(24) NOT NULL, current_version INT NOT NULL DEFAULT 0, source_type VARCHAR(24) NOT NULL,
    source_ticket_id BIGINT, hit_count INT NOT NULL DEFAULT 0, resolved_count INT NOT NULL DEFAULT 0,
    KEY idx_kb_status (status, category),
    FULLTEXT KEY idx_kb_text (title, symptom_summary, content_md) WITH PARSER ngram,
    FOREIGN KEY (source_ticket_id) REFERENCES ticket_order(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE kb_article_version (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    deleted BOOLEAN NOT NULL DEFAULT FALSE,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    article_id BIGINT NOT NULL, version_no INT NOT NULL, content_md MEDIUMTEXT NOT NULL,
    ai_diff_summary TEXT, submitter_id BIGINT, reviewer_id BIGINT, review_status VARCHAR(24) NOT NULL,
    review_comment TEXT, reviewed_at DATETIME(6), UNIQUE KEY uk_kb_version (article_id, version_no),
    FOREIGN KEY (article_id) REFERENCES kb_article(id), FOREIGN KEY (submitter_id) REFERENCES sys_user(id),
    FOREIGN KEY (reviewer_id) REFERENCES sys_user(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE ai_conversation (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    deleted BOOLEAN NOT NULL DEFAULT FALSE,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    conversation_id VARCHAR(36) NOT NULL UNIQUE, user_id BIGINT NOT NULL, title VARCHAR(160) NOT NULL,
    context_slot_json JSON, has_troubleshoot BOOLEAN NOT NULL DEFAULT FALSE, troubleshoot_outcome VARCHAR(24),
    linked_ticket_id BIGINT, last_active_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    KEY idx_conversation_user (user_id, last_active_at), FOREIGN KEY (user_id) REFERENCES sys_user(id),
    FOREIGN KEY (linked_ticket_id) REFERENCES ticket_order(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE ai_tool_audit_log (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    deleted BOOLEAN NOT NULL DEFAULT FALSE,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    trace_id VARCHAR(64) NOT NULL, conversation_id VARCHAR(36), user_id BIGINT NOT NULL,
    channel VARCHAR(16) NOT NULL, agent_type VARCHAR(32) NOT NULL, tool_name VARCHAR(100) NOT NULL,
    args_masked_json JSON, result_summary VARCHAR(255), success BOOLEAN NOT NULL, latency_ms BIGINT NOT NULL,
    prompt_tokens INT, completion_tokens INT, KEY idx_audit_trace (trace_id), KEY idx_audit_created (created_at),
    FOREIGN KEY (user_id) REFERENCES sys_user(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE sys_notification (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    deleted BOOLEAN NOT NULL DEFAULT FALSE,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    user_id BIGINT NOT NULL, type VARCHAR(32) NOT NULL, title VARCHAR(160) NOT NULL,
    content TEXT NOT NULL, biz_id BIGINT, is_read BOOLEAN NOT NULL DEFAULT FALSE,
    KEY idx_notification_user (user_id, is_read, created_at), FOREIGN KEY (user_id) REFERENCES sys_user(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE sys_attachment (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    deleted BOOLEAN NOT NULL DEFAULT FALSE,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    biz_type VARCHAR(24) NOT NULL, biz_id BIGINT, uploader_id BIGINT NOT NULL, file_name VARCHAR(255) NOT NULL,
    content_type VARCHAR(100) NOT NULL, file_size BIGINT NOT NULL, storage_path VARCHAR(512) NOT NULL, ocr_text TEXT,
    KEY idx_attachment_biz (biz_type, biz_id), FOREIGN KEY (uploader_id) REFERENCES sys_user(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE spring_ai_chat_memory (
    conversation_id VARCHAR(36) NOT NULL,
    content TEXT NOT NULL,
    type VARCHAR(10) NOT NULL CHECK (type IN ('USER', 'ASSISTANT', 'SYSTEM', 'TOOL')),
    timestamp TIMESTAMP(6) NOT NULL,
    KEY idx_chat_conversation_timestamp (conversation_id, timestamp)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
