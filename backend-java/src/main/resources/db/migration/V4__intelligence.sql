CREATE TABLE crm_v2_ai_settings (
 company_id VARCHAR(36) PRIMARY KEY, model VARCHAR(100) NOT NULL, instructions TEXT NOT NULL,
 knowledge TEXT NOT NULL, examples TEXT NOT NULL, encrypted_key TEXT NOT NULL, automatic BOOLEAN NOT NULL, core_enabled BOOLEAN NOT NULL DEFAULT FALSE,
 FOREIGN KEY(company_id) REFERENCES crm_v2_companies(id)
);

CREATE TABLE crm_v2_materials (
 id VARCHAR(36) PRIMARY KEY, company_id VARCHAR(36) NOT NULL, name VARCHAR(120) NOT NULL,
 size_bytes INTEGER NOT NULL, content MEDIUMTEXT NOT NULL, created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
 FOREIGN KEY(company_id) REFERENCES crm_v2_companies(id)
);

CREATE TABLE crm_v2_ai_jobs (
 id VARCHAR(36) PRIMARY KEY, company_id VARCHAR(36) NOT NULL, kind VARCHAR(20) NOT NULL, entity_id VARCHAR(36) NOT NULL,
 event_key VARCHAR(200) NOT NULL, status VARCHAR(20) NOT NULL, created_epoch BIGINT NOT NULL,
 UNIQUE(company_id,event_key), FOREIGN KEY(company_id) REFERENCES crm_v2_companies(id)
);

CREATE TABLE crm_v2_ai_insights (
 id VARCHAR(36) PRIMARY KEY, company_id VARCHAR(36) NOT NULL, kind VARCHAR(20) NOT NULL, entity_id VARCHAR(36) NOT NULL,
 summary TEXT NOT NULL, next_action TEXT NOT NULL, priority VARCHAR(20) NOT NULL, created_epoch BIGINT NOT NULL,
 FOREIGN KEY(company_id) REFERENCES crm_v2_companies(id)
);
