CREATE TABLE sys_user (id BIGINT PRIMARY KEY, preferences JSON);
CREATE TABLE async_task (
    id BIGINT AUTO_INCREMENT PRIMARY KEY, user_id BIGINT NOT NULL, resource_id BIGINT NOT NULL,
    type VARCHAR(40) NOT NULL, status VARCHAR(24) NOT NULL, stage VARCHAR(32),
    progress INT, processed_duration_ms BIGINT, total_duration_ms BIGINT, segment_count INT,
    input_json JSON NOT NULL, result_json JSON, error_code VARCHAR(60), error_message VARCHAR(1000),
    attempt INT NOT NULL DEFAULT 0, lease_owner VARCHAR(36), lease_until TIMESTAMP(3) NULL, heartbeat_at TIMESTAMP(3) NULL,
    idempotency_key VARCHAR(150),
    created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    UNIQUE KEY task_idempotent (user_id, type, idempotency_key),
    INDEX task_by_user (user_id, status, created_at), INDEX task_queue (status, type, lease_until, id)
);
CREATE TABLE task_attempt (
    id BIGINT AUTO_INCREMENT PRIMARY KEY, task_id BIGINT NOT NULL, attempt_no INT NOT NULL,
    started_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3), finished_at TIMESTAMP(3) NULL,
    status VARCHAR(24) NOT NULL, error_summary VARCHAR(1000), checkpoint_json JSON,
    UNIQUE KEY attempt_no (task_id, attempt_no),
    FOREIGN KEY (task_id) REFERENCES async_task(id) ON DELETE CASCADE
);
CREATE TABLE task_event (
    id BIGINT AUTO_INCREMENT PRIMARY KEY, task_id BIGINT NOT NULL, sequence BIGINT NOT NULL,
    event_type VARCHAR(32) NOT NULL, payload_json JSON NOT NULL, created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    UNIQUE KEY event_sequence (task_id, sequence), INDEX event_retention (created_at),
    FOREIGN KEY (task_id) REFERENCES async_task(id) ON DELETE CASCADE
);
CREATE TABLE ai_provider (
 id BIGINT PRIMARY KEY AUTO_INCREMENT,
 user_id BIGINT NOT NULL,
 name VARCHAR(120) NOT NULL,
 provider_type VARCHAR(40) NOT NULL,
 api_protocol VARCHAR(40) NOT NULL,
 base_url VARCHAR(600) NOT NULL,
 encrypted_key VARBINARY(4096) NULL,
 key_version INT NOT NULL DEFAULT 0,
 enabled BOOLEAN NOT NULL DEFAULT TRUE,
 timeout_ms INT NOT NULL,
 max_retries INT NOT NULL DEFAULT 0,
 extra_config_json JSON NOT NULL,
 revision BIGINT NOT NULL DEFAULT 1,
 created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
 updated_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
 UNIQUE KEY uq_provider_name (user_id,name),
 FOREIGN KEY (user_id) REFERENCES sys_user(id) ON DELETE CASCADE
);

CREATE TABLE ai_model (
 id BIGINT PRIMARY KEY AUTO_INCREMENT,
 provider_id BIGINT NOT NULL,
 model_identifier VARCHAR(200) NOT NULL,
 display_name VARCHAR(200) NOT NULL,
 capabilities_json JSON NOT NULL,
 enabled BOOLEAN NOT NULL DEFAULT TRUE,
 UNIQUE KEY uq_provider_model (provider_id,model_identifier),
 FOREIGN KEY (provider_id) REFERENCES ai_provider(id) ON DELETE CASCADE
);

CREATE TABLE ai_model_binding (
 user_id BIGINT NOT NULL,
 purpose VARCHAR(30) NOT NULL,
 model_id BIGINT NOT NULL,
 PRIMARY KEY (user_id,purpose),
 FOREIGN KEY (user_id) REFERENCES sys_user(id) ON DELETE CASCADE,
 FOREIGN KEY (model_id) REFERENCES ai_model(id) ON DELETE CASCADE
);

CREATE TABLE ai_model_usage (
 id BIGINT PRIMARY KEY AUTO_INCREMENT,
 user_id BIGINT NOT NULL,
 task_id BIGINT NULL,
 provider_id BIGINT NULL,
 provider_name VARCHAR(120) NULL,
 model_identifier VARCHAR(200) NOT NULL,
 purpose VARCHAR(40) NOT NULL,
 input_tokens BIGINT NULL,
 output_tokens BIGINT NULL,
 total_tokens BIGINT NULL,
 occurred_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
 KEY idx_ai_usage_user_time (user_id,occurred_at),
 FOREIGN KEY (user_id) REFERENCES sys_user(id) ON DELETE CASCADE
);
CREATE TABLE agent_chat_group (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    user_id BIGINT NOT NULL,
    name VARCHAR(100) NOT NULL,
    created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    UNIQUE KEY agent_group_owner_name (user_id, name),
    FOREIGN KEY (user_id) REFERENCES sys_user(id) ON DELETE CASCADE
);

CREATE TABLE agent_chat (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    user_id BIGINT NOT NULL,
    group_id BIGINT NULL,
    title VARCHAR(120) NOT NULL,
    favorited BOOLEAN NOT NULL DEFAULT FALSE,
    model_id BIGINT NULL,
    approval VARCHAR(20) NOT NULL DEFAULT 'CHANGES',
    run_token CHAR(36) NULL,
    run_until TIMESTAMP(3) NULL,
    run_state JSON NULL,
    created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    KEY agent_chat_owner_activity (user_id, updated_at, id),
    FOREIGN KEY (user_id) REFERENCES sys_user(id) ON DELETE CASCADE,
    FOREIGN KEY (group_id) REFERENCES agent_chat_group(id) ON DELETE SET NULL,
    FOREIGN KEY (model_id) REFERENCES ai_model(id) ON DELETE SET NULL
);

CREATE TABLE agent_chat_message (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    chat_id BIGINT NOT NULL,
    role VARCHAR(16) NOT NULL,
    text MEDIUMTEXT NOT NULL,
    details JSON NULL,
    attachments JSON NOT NULL,
    created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    KEY agent_message_history (chat_id, id),
    FOREIGN KEY (chat_id) REFERENCES agent_chat(id) ON DELETE CASCADE
);

CREATE TABLE agent_chat_pending (
    id CHAR(36) PRIMARY KEY,
    chat_id BIGINT NOT NULL,
    kind VARCHAR(16) NOT NULL,
    tool VARCHAR(40) NOT NULL,
    title VARCHAR(120) NOT NULL,
    description VARCHAR(4000) NOT NULL,
    options JSON NOT NULL,
    payload JSON NOT NULL,
    attachment_message_id BIGINT NULL,
    UNIQUE KEY agent_chat_single_pending (chat_id),
    FOREIGN KEY (chat_id) REFERENCES agent_chat(id) ON DELETE CASCADE
);
ALTER TABLE async_task
    MODIFY resource_id BIGINT NULL,
    ADD COLUMN agent_chat_id BIGINT,
    ADD CONSTRAINT async_task_agent_chat FOREIGN KEY (agent_chat_id) REFERENCES agent_chat(id) ON DELETE CASCADE;
ALTER TABLE agent_chat ADD COLUMN strength VARCHAR(12) NOT NULL DEFAULT 'BALANCED';

CREATE TABLE agent_chat_attachment (
    message_id BIGINT NOT NULL,
    file_index TINYINT UNSIGNED NOT NULL,
    contents MEDIUMBLOB NOT NULL,
    PRIMARY KEY (message_id,file_index),
    FOREIGN KEY (message_id) REFERENCES agent_chat_message(id) ON DELETE CASCADE
);
