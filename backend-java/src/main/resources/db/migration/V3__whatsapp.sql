CREATE TABLE crm_v2_whatsapp_channels (
 company_id VARCHAR(36) PRIMARY KEY, waba_id VARCHAR(100) NOT NULL, phone_id VARCHAR(100) NOT NULL UNIQUE,
 encrypted_token TEXT NOT NULL, verified BOOLEAN NOT NULL, subscribed BOOLEAN NOT NULL DEFAULT FALSE, expires_at BIGINT, FOREIGN KEY(company_id) REFERENCES crm_v2_companies(id)
);

CREATE TABLE crm_v2_conversations (
 id VARCHAR(36) PRIMARY KEY, company_id VARCHAR(36) NOT NULL, contact_key VARCHAR(180) NOT NULL,
 phone VARCHAR(60) NOT NULL, bsuid VARCHAR(160) NOT NULL, name VARCHAR(255) NOT NULL, lead_id VARCHAR(36),
 read_id BIGINT NOT NULL, archived BOOLEAN NOT NULL, archived_at BIGINT, archive_reason VARCHAR(255) NOT NULL,
 ai_paused BOOLEAN NOT NULL, last_received BIGINT NOT NULL, last_event BIGINT NOT NULL,
 UNIQUE(company_id,contact_key), FOREIGN KEY(company_id) REFERENCES crm_v2_companies(id)
);

CREATE TABLE crm_v2_messages (
 id BIGINT AUTO_INCREMENT PRIMARY KEY, company_id VARCHAR(36) NOT NULL, conversation_id VARCHAR(36) NOT NULL,
 meta_id VARCHAR(200) NOT NULL, direction VARCHAR(16) NOT NULL, kind VARCHAR(40) NOT NULL, body TEXT NOT NULL,
 event_time BIGINT NOT NULL, delivery_status VARCHAR(32), referral_id VARCHAR(200) NOT NULL,
 UNIQUE(company_id,meta_id), FOREIGN KEY(conversation_id) REFERENCES crm_v2_conversations(id)
);

CREATE TABLE crm_v2_meta_attempts (
 state_hash VARCHAR(64) PRIMARY KEY, user_id VARCHAR(36) NOT NULL, session_hash VARCHAR(64) NOT NULL,
 phase VARCHAR(16) NOT NULL, selection MEDIUMTEXT NOT NULL, expires_at BIGINT NOT NULL,
 FOREIGN KEY(user_id) REFERENCES crm_v2_users(id)
);
