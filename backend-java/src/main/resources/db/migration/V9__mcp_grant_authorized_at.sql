-- Existing grants without an original consent timestamp cannot send WhatsApp replies.
ALTER TABLE crm_v2_mcp_grants ADD COLUMN authorized_at BIGINT NOT NULL DEFAULT 0;
