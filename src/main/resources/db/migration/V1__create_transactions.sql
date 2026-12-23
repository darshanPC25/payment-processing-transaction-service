-- Matches the table Hibernate created before migrations existed, so existing databases are left as they are.
CREATE TABLE IF NOT EXISTS transactions (
    id              UUID           NOT NULL PRIMARY KEY,
    sender_id       UUID           NOT NULL,
    receiver_id     UUID           NOT NULL,
    amount          NUMERIC(19, 4) NOT NULL,
    status          VARCHAR(255)   NOT NULL,
    idempotency_key VARCHAR(255)   NOT NULL UNIQUE,
    created_at      TIMESTAMP(6)   NOT NULL,
    updated_at      TIMESTAMP(6)   NOT NULL
);
