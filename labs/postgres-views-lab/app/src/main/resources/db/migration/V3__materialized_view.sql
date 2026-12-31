-- Materialized view: onaylanmış siparişlerin ürün bazlı özeti
-- Sonuç diske yazılır, okuma hızlıdır. Yenilenene kadar bayat kalır.
CREATE MATERIALIZED VIEW urun_satis_ozet AS
SELECT
    k.urun                         AS urun,
    SUM(k.adet)                    AS toplam_adet,
    SUM(k.adet * k.birim_fiyat)    AS toplam_ciro
FROM siparis_kalemleri k
JOIN siparisler s ON s.id = k.siparis_id
WHERE s.durum = 'onaylandi'
GROUP BY k.urun
WITH DATA;

-- REFRESH ... CONCURRENTLY için benzersiz indeks zorunludur
CREATE UNIQUE INDEX urun_satis_ozet_urun_idx ON urun_satis_ozet (urun);

CREATE INDEX urun_satis_ozet_ciro_idx ON urun_satis_ozet (toplam_ciro);
