CREATE INDEX ix_v2_sessions_expiry ON crm_v2_sessions(expires_at);
CREATE INDEX ix_v2_leads_company_stage ON crm_v2_leads(company_id,stage);
CREATE INDEX ix_v2_tasks_company_status ON crm_v2_tasks(company_id,status);
CREATE INDEX ix_v2_messages_conversation ON crm_v2_messages(company_id,conversation_id,event_time);
CREATE INDEX ix_v2_conversations_company_state ON crm_v2_conversations(company_id,archived,last_event);
CREATE INDEX ix_v2_ai_jobs_dispatch ON crm_v2_ai_jobs(status,created_epoch);
CREATE INDEX ix_v2_ai_jobs_company ON crm_v2_ai_jobs(company_id,created_epoch);
