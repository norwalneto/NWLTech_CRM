CREATE TABLE crm_v2_leads (
 id VARCHAR(36) PRIMARY KEY, company_id VARCHAR(36) NOT NULL,
 place_id VARCHAR(120), name VARCHAR(255) NOT NULL, phone VARCHAR(60) NOT NULL,
 phone_key VARCHAR(32), whatsapp_link VARCHAR(255) NOT NULL, address TEXT NOT NULL,
 city VARCHAR(120) NOT NULL, niche VARCHAR(120) NOT NULL, website TEXT NOT NULL,
 has_site BOOLEAN NOT NULL, rating DOUBLE NOT NULL, total_reviews VARCHAR(30) NOT NULL,
 stage VARCHAR(40) NOT NULL, notes TEXT NOT NULL, created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
 FOREIGN KEY(company_id) REFERENCES crm_v2_companies(id),
 UNIQUE(company_id, phone_key), UNIQUE(company_id, place_id)
);

CREATE TABLE crm_v2_tasks (
 id VARCHAR(36) PRIMARY KEY, company_id VARCHAR(36) NOT NULL, lead_id VARCHAR(36),
 title VARCHAR(255) NOT NULL, description TEXT NOT NULL, due_at TIMESTAMP,
 status VARCHAR(16) NOT NULL, source VARCHAR(40) NOT NULL, dedupe_key VARCHAR(160),
 created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP, UNIQUE(company_id,dedupe_key),
 FOREIGN KEY(company_id) REFERENCES crm_v2_companies(id)
);
