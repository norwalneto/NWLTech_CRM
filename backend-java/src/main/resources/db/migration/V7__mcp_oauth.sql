CREATE TABLE crm_v2_mcp_clients (
 id VARCHAR(36) PRIMARY KEY,
 company_id VARCHAR(36) NOT NULL,
 label VARCHAR(80) NOT NULL,
 provider VARCHAR(24) NOT NULL,
 redirect_uri VARCHAR(1000) NOT NULL,
 scopes VARCHAR(160) NOT NULL,
 active BOOLEAN NOT NULL DEFAULT TRUE,
 created_at BIGINT NOT NULL,
 last_authorized_at BIGINT,
 FOREIGN KEY (company_id) REFERENCES crm_v2_companies(id)
);
CREATE INDEX crm_v2_mcp_clients_company_idx ON crm_v2_mcp_clients(company_id);
CREATE TABLE crm_v2_mcp_codes (
 code_hash VARCHAR(64) PRIMARY KEY,
 client_id VARCHAR(36) NOT NULL,
 user_id VARCHAR(36) NOT NULL,
 challenge VARCHAR(43) NOT NULL,
 scopes VARCHAR(160) NOT NULL,
 expires_at BIGINT NOT NULL,
 FOREIGN KEY(client_id) REFERENCES crm_v2_mcp_clients(id),
 FOREIGN KEY(user_id) REFERENCES crm_v2_users(id)
);
CREATE TABLE crm_v2_mcp_grants (
 id VARCHAR(36) PRIMARY KEY,
 client_id VARCHAR(36) NOT NULL,
 user_id VARCHAR(36) NOT NULL,
 access_hash VARCHAR(64) NOT NULL UNIQUE,
 refresh_hash VARCHAR(64) NOT NULL UNIQUE,
 scopes VARCHAR(160) NOT NULL,
 access_expires BIGINT NOT NULL,
 refresh_expires BIGINT NOT NULL,
 FOREIGN KEY(client_id) REFERENCES crm_v2_mcp_clients(id),
 FOREIGN KEY(user_id) REFERENCES crm_v2_users(id)
);
CREATE INDEX crm_v2_mcp_grants_client_idx ON crm_v2_mcp_grants(client_id);
