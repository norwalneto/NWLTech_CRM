CREATE TABLE dot_attempts (
 conversation_id TEXT NOT NULL,
 message_id INTEGER NOT NULL,
 status TEXT NOT NULL CHECK(status IN ('RESERVED','SENT','REVIEW')),
 created_at INTEGER NOT NULL DEFAULT (unixepoch()),
 PRIMARY KEY(conversation_id,message_id)
);
