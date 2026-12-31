# PostgreSQL View ve Materialized View - Spring Boot Örneği

Bu proje, PostgreSQL'de **view** ve **materialized view** kullanımını Spring Boot + JPA ile gösterir. Şema ve view'ler Flyway migration'ları ile oluşturulur.

## Teknolojiler

- Java 17+, Spring Boot 3.4
- Spring Data JPA (Hibernate)
- Flyway (şema ve view yönetimi)
- PostgreSQL 16
- Lombok

## Proje yapısı

```
app/src/main/resources/db/migration/
├── V1__schema.sql              Tablolar ve örnek veri
├── V2__views.sql               View'ler (aktif_musteriler, siparis_toplamlari)
└── V3__materialized_view.sql   Materialized view (urun_satis_ozet) ve indeksler
```

| Bileşen | Tür | Açıklama |
|---------|-----|----------|
| `aktif_musteriler` | View | Aktif müşteriler, `tc_no` dahil değil |
| `siparis_toplamlari` | View | JOIN + GROUP BY, her okumada hesaplanır |
| `urun_satis_ozet` | Materialized view | Veriyi saklar, `REFRESH` ile yenilenir |

Entity sınıfları `@Immutable` ile işaretlidir. Bu view'lere yalnızca okuma yapılır, Hibernate yazma denemez.

## Çalıştırma

### 1. PostgreSQL'i başlat

```bash
docker compose up -d
```

### 2. Uygulamayı çalıştır

```bash
cd app
mvn spring-boot:run
```

Flyway migration'ları ilk açılışta otomatik çalışır.

## API

| Metot | Yol | Açıklama |
|-------|-----|----------|
| GET | `/api/aktif-musteriler` | `aktif_musteriler` view'inden okur |
| GET | `/api/siparis-toplamlari` | `siparis_toplamlari` view'inden okur. `?durum=onaylandi` ile filtrelenir |
| GET | `/api/urun-ozet` | Materialized view'den okur |
| POST | `/api/urun-ozet/yenile` | Materialized view'i `CONCURRENTLY` yeniler |
| POST | `/api/siparis-kalemleri` | Kaynak tabloya kalem ekler (demo için) |

## Deneme senaryosu: materialized view bayatlığı

```bash
# 1. Mevcut özet
curl localhost:8080/api/urun-ozet

# 2. Kaynak tabloya yeni kalem ekle (Klavye, 10 adet, 450 TL)
curl -X POST localhost:8080/api/siparis-kalemleri \
  -H "Content-Type: application/json" \
  -d '{"siparisId": 1, "urun": "Klavye", "adet": 10, "birimFiyat": 450.00}'

# 3. Özet hâlâ eski değeri gösterir
curl localhost:8080/api/urun-ozet

# 4. Yenile
curl -X POST localhost:8080/api/urun-ozet/yenile

# 5. Artık güncel
curl localhost:8080/api/urun-ozet
```

Aynı kalem eklemesinden sonra `/api/siparis-toplamlari` hemen güncel sonucu döner. Çünkü normal view her sorguda çalışır.

## Zamanlanmış yenileme

`application.yml` içindeki `app.refresh.cron` değeri, materialized view'in otomatik yenileme zamanını belirler. Varsayılan değer her 5 dakikadır.

## Önemli notlar

- `REFRESH ... CONCURRENTLY` için benzersiz indeks zorunludur (`urun_satis_ozet_urun_idx`).
- `security_invoker` ve `security_barrier` gibi seçenekler SQL tarafında V2 migration'ında tanımlanmıştır. Bu seçenekler PostgreSQL 15 ve üzeri sürümlerde desteklenir.
