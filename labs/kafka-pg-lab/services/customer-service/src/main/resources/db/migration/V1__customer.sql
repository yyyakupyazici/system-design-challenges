CREATE TABLE customer (
    id         bigint PRIMARY KEY,
    name       text        NOT NULL,
    status     text        NOT NULL DEFAULT 'ACTIVE',
    created_at timestamptz NOT NULL DEFAULT now()
);

-- 1000 müşteri; her 50. müşteri BLOCKED (işlemleri reddedilir)
INSERT INTO customer (id, name, status)
SELECT g, 'Müşteri ' || g, CASE WHEN g % 50 = 0 THEN 'BLOCKED' ELSE 'ACTIVE' END
FROM generate_series(1, 1000) g;

-- Backoffice için bakiye görünümü (wallet olaylarından beslenen read model)
CREATE TABLE balance_view (
    wallet_id   bigint PRIMARY KEY,
    customer_id bigint         NOT NULL,
    currency    text           NOT NULL,
    amount      numeric(20, 2) NOT NULL,
    updated_at  timestamptz    NOT NULL
);
CREATE INDEX balance_view_customer ON balance_view (customer_id);

-- İdempotent consumer: işlenmiş olaylar
CREATE TABLE processed_event (
    event_id     uuid PRIMARY KEY,
    processed_at timestamptz NOT NULL DEFAULT now()
);
