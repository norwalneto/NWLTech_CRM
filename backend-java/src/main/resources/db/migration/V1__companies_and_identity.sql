CREATE TABLE crm_v2_companies (
 id VARCHAR(36) PRIMARY KEY, name VARCHAR(160) NOT NULL, description TEXT NOT NULL, website VARCHAR(255) NOT NULL DEFAULT '', public_email VARCHAR(254) NOT NULL DEFAULT '', public_phone VARCHAR(60) NOT NULL DEFAULT '', city VARCHAR(120) NOT NULL DEFAULT '', registration_document VARCHAR(40) NOT NULL DEFAULT '',
 created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE crm_v2_users (
 id VARCHAR(36) PRIMARY KEY, company_id VARCHAR(36) NOT NULL,
 email VARCHAR(254) NOT NULL UNIQUE, password_hash VARCHAR(255) NOT NULL,
 role VARCHAR(16) NOT NULL, active BOOLEAN NOT NULL, expires_at BIGINT,
 FOREIGN KEY (company_id) REFERENCES crm_v2_companies(id)
);

CREATE TABLE crm_v2_sessions (
 token_hash VARCHAR(64) PRIMARY KEY, user_id VARCHAR(36) NOT NULL,
 expires_at BIGINT NOT NULL, FOREIGN KEY(user_id) REFERENCES crm_v2_users(id)
);

CREATE TABLE crm_v2_otp (
 otp_key VARCHAR(64) PRIMARY KEY, nonce VARCHAR(36) NOT NULL, code_hash VARCHAR(64) NOT NULL,
 password_version VARCHAR(64) NOT NULL, expires_at BIGINT NOT NULL, attempts INTEGER NOT NULL, issued_at BIGINT NOT NULL
);

CREATE TABLE crm_v2_invites (
 email VARCHAR(254) PRIMARY KEY, token_hash VARCHAR(64) NOT NULL UNIQUE, expires_at BIGINT NOT NULL
);

CREATE TABLE crm_v2_company_logos (
 company_id VARCHAR(36) PRIMARY KEY, mime VARCHAR(40) NOT NULL, data MEDIUMBLOB NOT NULL,
 FOREIGN KEY (company_id) REFERENCES crm_v2_companies(id)
);
