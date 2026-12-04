CREATE TABLE wallet (
    id          bigserial PRIMARY KEY,
    customer_id bigint         NOT NULL,
    currency    text           NOT NULL,
    balance     numeric(20, 2) NOT NULL,
    version     bigint         NOT NULL DEFAULT 0,
    UNIQUE (customer_id, currency)
);

-- customer_id 0 = SİSTEM KOMİSYON CÜZDANI (her işlemde güncellenir: sıcak satır + sıcak key)
INSERT INTO wallet (customer_id, currency, balance) VALUES (0, 'TRY', 0);
INSERT INTO wallet (customer_id, currency, balance)
SELECT g, 'TRY', 1000000 FROM generate_series(1, 1000) g;

-- Outbox: Debezium bu tabloyu WAL'dan okuyup Kafka'ya taşır
CREATE TABLE outbox (
    id            uuid PRIMARY KEY,
    aggregatetype text        NOT NULL,
    aggregateid   text        NOT NULL,
    type          text        NOT NULL,
    payload       jsonb       NOT NULL,
    created_at    timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE processed_event (
    event_id     uuid PRIMARY KEY,
    processed_at timestamptz NOT NULL DEFAULT now()
);
