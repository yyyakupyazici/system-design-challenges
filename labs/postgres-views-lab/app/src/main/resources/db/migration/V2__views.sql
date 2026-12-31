-- 1) Basit view: aktif müşteriler (tc_no gizli)
CREATE VIEW aktif_musteriler AS
SELECT id, ad, email, olusturma
FROM musteriler
WHERE aktif = TRUE;

-- 2) Karmaşık sorgu: sipariş bazında toplam tutar
--    Sorgu her okunduğunda çalışır, veri saklanmaz.
CREATE VIEW siparis_toplamlari AS
SELECT
    s.id                              AS siparis_id,
    m.ad                              AS musteri,
    s.tarih                           AS tarih,
    s.durum                           AS durum,
    SUM(k.adet * k.birim_fiyat)       AS toplam_tutar
FROM siparisler s
JOIN musteriler m        ON m.id = s.musteri_id
JOIN siparis_kalemleri k ON k.siparis_id = s.id
GROUP BY s.id, m.ad, s.tarih, s.durum;

-- 3) Güvenlik: view, çağıran kullanıcının yetkileriyle çalışır (PostgreSQL 15+)
CREATE VIEW aktif_musteriler_invoker
WITH (security_invoker = true) AS
SELECT id, ad, email, olusturma
FROM musteriler
WHERE aktif = TRUE;
