CREATE TABLE dbs.notification_audit (
    id BIGSERIAL PRIMARY KEY,
    template_id VARCHAR(255),
    recipient_email VARCHAR(320),
    reference TEXT,
    notification_id VARCHAR(255),
    sent_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX idx_notification_audit_sent_at
    ON dbs.notification_audit (sent_at);
