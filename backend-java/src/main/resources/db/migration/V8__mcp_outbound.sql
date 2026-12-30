CREATE TABLE crm_v2_mcp_outbound (
 id VARCHAR(36) PRIMARY KEY,
 company_id VARCHAR(36) NOT NULL,
 name VARCHAR(100) NOT NULL,
 endpoint VARCHAR(1500) NOT NULL,
 selected BOOLEAN NOT NULL DEFAULT FALSE,
 created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
 FOREIGN KEY(company_id) REFERENCES crm_v2_companies(id)
);
CREATE INDEX crm_v2_mcp_outbound_company_idx ON crm_v2_mcp_outbound(company_id);
