CREATE TABLE trade (
    id         uuid PRIMARY KEY,
    buyer_id   bigint         NOT NULL,
    seller_id  bigint         NOT NULL,
    asset      text           NOT NULL,
    quantity   numeric(20, 8) NOT NULL,
    price      numeric(20, 2) NOT NULL,
    amount     numeric(20, 2) NOT NULL,
    commission numeric(20, 2) NOT NULL,
    created_at timestamptz    NOT NULL DEFAULT now()
);

CREATE TABLE outbox (
    id            uuid PRIMARY KEY,
    aggregatetype text        NOT NULL,
    aggregateid   text        NOT NULL,
    type          text        NOT NULL,
    payload       jsonb       NOT NULL,
    created_at    timestamptz NOT NULL DEFAULT now()
);
