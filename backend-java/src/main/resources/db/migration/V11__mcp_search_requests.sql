-- Reserve a search request before contacting the billable provider.
CREATE TABLE crm_v2_mcp_search_requests (
    company_id VARCHAR(36) NOT NULL,
    request_id VARCHAR(36) NOT NULL,
    attempted_at BIGINT NOT NULL,
    state VARCHAR(24) NOT NULL,
    encontrados BIGINT,
    novos BIGINT,
    duplicados BIGINT,
    invalidos BIGINT,
    PRIMARY KEY(company_id, request_id),
    FOREIGN KEY(company_id) REFERENCES crm_v2_companies(id)
);
CREATE INDEX crm_v2_mcp_search_attempt_idx ON crm_v2_mcp_search_requests(company_id, attempted_at);
