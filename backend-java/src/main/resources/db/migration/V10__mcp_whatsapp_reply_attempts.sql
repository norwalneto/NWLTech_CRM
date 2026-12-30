-- A reservation exists before an external WhatsApp send. On an uncertain outcome,
-- leave it in place so the same inbound message cannot be attempted twice.
CREATE TABLE crm_v2_mcp_wa_reply_attempts (
    company_id VARCHAR(36) NOT NULL,
    conversation_id VARCHAR(36) NOT NULL,
    inbound_id BIGINT NOT NULL,
    attempted_at BIGINT NOT NULL,
    confirmed_outbound_id BIGINT,
    PRIMARY KEY (company_id, inbound_id),
    FOREIGN KEY(company_id) REFERENCES crm_v2_companies(id),
    FOREIGN KEY(conversation_id) REFERENCES crm_v2_conversations(id)
);
CREATE INDEX crm_v2_mcp_wa_reply_history_idx
    ON crm_v2_mcp_wa_reply_attempts(company_id, conversation_id, confirmed_outbound_id);
