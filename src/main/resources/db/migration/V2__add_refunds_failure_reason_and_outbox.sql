ALTER TABLE transactions ADD COLUMN type VARCHAR(20) DEFAULT 'PAYMENT' NOT NULL;
ALTER TABLE transactions ADD COLUMN failure_reason VARCHAR(50);
ALTER TABLE transactions ADD COLUMN refund_of UUID REFERENCES transactions (id);

CREATE INDEX idx_transactions_sender_created ON transactions (sender_id, created_at);
CREATE INDEX idx_transactions_receiver_created ON transactions (receiver_id, created_at);
CREATE INDEX idx_transactions_status_updated ON transactions (status, updated_at);
CREATE INDEX idx_transactions_refund_of ON transactions (refund_of);

-- Events are written in the same database transaction as the payment's final status, then sent to Kafka,
-- so a Kafka outage delays notifications but never loses them.
CREATE TABLE outbox_events (
    id             UUID          NOT NULL PRIMARY KEY,
    transaction_id UUID          NOT NULL REFERENCES transactions (id),
    payload        VARCHAR(4000) NOT NULL,
    created_at     TIMESTAMP(6)  NOT NULL,
    published_at   TIMESTAMP(6)
);

CREATE INDEX idx_outbox_events_unpublished ON outbox_events (published_at, created_at);
