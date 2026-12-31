-- Temel tablolar
CREATE TABLE musteriler (
    id          BIGSERIAL PRIMARY KEY,
    ad          TEXT NOT NULL,
    email       TEXT NOT NULL UNIQUE,
    tc_no       TEXT,
    aktif       BOOLEAN NOT NULL DEFAULT TRUE,
    olusturma   DATE NOT NULL DEFAULT CURRENT_DATE
);

CREATE TABLE siparisler (
    id           BIGSERIAL PRIMARY KEY,
    musteri_id   BIGINT NOT NULL REFERENCES musteriler (id),
    tarih        DATE NOT NULL,
    durum        TEXT NOT NULL CHECK (durum IN ('beklemede', 'onaylandi', 'iptal'))
);

CREATE TABLE siparis_kalemleri (
    id           BIGSERIAL PRIMARY KEY,
    siparis_id   BIGINT NOT NULL REFERENCES siparisler (id),
    urun         TEXT NOT NULL,
    adet         INT NOT NULL CHECK (adet > 0),
    birim_fiyat  NUMERIC(10, 2) NOT NULL
);

-- Örnek veriler
INSERT INTO musteriler (ad, email, tc_no, aktif, olusturma) VALUES
    ('Ayşe Yılmaz',  'ayse@ornek.com',   '11111111110', TRUE,  '2025-01-10'),
    ('Mehmet Kaya',  'mehmet@ornek.com', '22222222220', TRUE,  '2025-03-22'),
    ('Zeynep Demir', 'zeynep@ornek.com', '33333333330', FALSE, '2024-11-05');

INSERT INTO siparisler (musteri_id, tarih, durum) VALUES
    (1, '2026-01-15', 'onaylandi'),
    (1, '2026-02-03', 'onaylandi'),
    (2, '2026-02-10', 'beklemede'),
    (2, '2026-03-01', 'iptal'),
    (3, '2026-03-05', 'onaylandi');

INSERT INTO siparis_kalemleri (siparis_id, urun, adet, birim_fiyat) VALUES
    (1, 'Klavye',    2, 450.00),
    (1, 'Mouse',     1, 250.00),
    (2, 'Monitör',   1, 8500.00),
    (3, 'Kulaklık',  3, 900.00),
    (4, 'Webcam',    1, 1200.00),
    (5, 'Klavye',    1, 450.00);
