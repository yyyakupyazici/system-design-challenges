# Canlı Sistem Ustalığı: Kubernetes + Debezium + Kafka + PostgreSQL + gRPC

Bir domain architect'in, canlıya çıkacak büyük bir microservice sistemini **üretimde ayakta tutacak** derinlikte tanıması için eğitim yolu.

## Hedef sistem profili

| Katman | Teknoloji |
|---|---|
| Servisler | Java 21, Spring Boot, microservice'ler |
| Çalışma ortamı | Kubernetes |
| Servisler arası senkron | gRPC |
| Olaylar | Outbox tablosu → Debezium (outbox event router) → Kafka |
| Kafka | 12 partition'lı topic'ler, replication factor 3 |
| Veritabanı | PostgreSQL, **tüm servisler için tek DB**, PgBouncer yok |
| İstemciler | Mobil uygulama, React backoffice |

## Başlangıç olayı (2026-12-03, UAT)

- `…-wallet` topic'inde 471 bin mesajın **%88,5'i tek partition'da** (partition 1). Diğer 11 partition'ın her biri ≈ %1.
- Consumer'lar timeout aldı. Hipotez: sıcak partition yükü tek consumer'a topluyor + tek ve havuzsuz (PgBouncer'sız) DB yavaşlıyor → `max.poll.interval.ms` aşılıyor → rebalance fırtınası.
- Consumer'lar için ortak bir şablon yok; her ekip farklı yazıyor.

## Modüller

Sıra, canlıya çıkışta en çok can yakacak konulara göre.

### Modül 1: Kafka consumer'larını sağlam yapmak
1. Partition, key, sıralama, consumer group (lab: sıcak partition'ı birebir üretmek)
2. Poll döngüsü ve rebalance fırtınası (`max.poll.records`, `max.poll.interval.ms`, `session.timeout.ms`)
3. Rebalance'ı ucuzlatmak: cooperative-sticky, static membership, graceful shutdown
4. Commit stratejileri ve en-az-bir-kez teslim: idempotent consumer
5. Hata yönetimi: retry, dead-letter topic, poison pill (Spring Kafka `DefaultErrorHandler`)
6. Backpressure: DB yavaşlayınca consumer'ı yavaşlatmak (concurrency, batch, pause/resume)
7. Sıcak key çözümleri: domain modeli (sistem cüzdanları), key tasarımı, ayrı topic
8. **Çıktı:** şirket için standart consumer şablonu

### Modül 2: PostgreSQL performansı
`EXPLAIN (ANALYZE, BUFFERS)`, indeks türleri ve seçimi, `pg_stat_statements`, kilitler ve `pg_blocking_pids`, uzun / `idle in transaction` transaction'lar, MVCC, vacuum ve bloat, bağlantı havuzu (Hikari boyutlandırma + PgBouncer transaction mode), `statement_timeout` / `lock_timeout`, partitioning, tek DB'yi paylaşan servisler (şema, rol, kaynak izolasyonu).

### Modül 3: Debezium ve CDC
Replication slot ve WAL tutma (disk doldurma riski), snapshot, outbox event router ayarları (key, topic yönlendirme), sıralama garantileri, büyük transaction'lar, şema değişikliği, heartbeat, PostgreSQL failover'da slot, outbox tablosu temizliği.

### Modül 4: gRPC performansı
HTTP/2 ve uzun ömürlü bağlantılar, Kubernetes'te yük dengeleme tuzağı (headless service + client-side LB ya da mesh), deadline ve yayılımı, retry/hedging, keepalive, mesaj boyutu, streaming vs unary, hata kodları, interceptor'lar.

### Modül 5: Cache: nereye, neden, nasıl temizlenir?
Mobil, gateway/BFF, servis içi (Caffeine), dağıtık (Redis), DB tarafı (read replica, materialized view); Debezium ile cache invalidation; stampede; backoffice sorguları.

### Modül 6: Dayanıklılık
Timeout bütçesi, circuit breaker, bulkhead, retry fırtınası, load shedding (Challenge 033 bu modüle uyarlanır).

### Modül 7: Kubernetes'te çalışma zamanı
JVM ve container belleği, request/limit, probe'lar (liveness tuzağı), graceful shutdown ve deploy sırasında rebalance, HPA/KEDA (lag'e göre ölçeklenme), PDB.

### Modül 8: Servisler arası tutarlılık
Outbox, saga, read model'ler (CQRS), backoffice raporlarının OLTP veritabanını yormaması.

### Modül 9: Gözlemlenebilirlik
gRPC ve Kafka boyunca trace (header ile context taşıma), RED/USE metrikleri, lag alarmları, PostgreSQL izleme.

### Modül 10: Canlıya çıkış hazırlığı
Yük testi (k6/Gatling), kapasite planı, kaos testleri, go-live kontrol listesi, runbook'lar.

## Her dersin formatı

1. **Kavram:** yavaş, benzetmelerle.
2. **Canlı lab:** problemi gerçekten üret, ölç, düzelt, tekrar ölç.
3. **Senin sistemine uygulama:** "Sizde bunu nereden kontrol edersin?" + kontrol listesi.
4. **Challenge:** modül sonunda senin mimarine benzeyen bir senaryo.

## İlerleme

| Ders | Durum |
|---|---|
| 1.1 Partition, key, sıralama, consumer group | ✅ anlatıldı, lab: sıcak partition üretildi ([lab](../../labs/kafka-pg-lab/)) |
| Lab platformu: trade/wallet/customer (2'şer pod), outbox + Debezium, Grafana + Loki | ✅ kuruldu ([platform](../../labs/kafka-pg-lab/#platform-trade--wallet--customer--grafana)) |
| 1.2 Poll döngüsü ve rebalance fırtınası | ⏭️ sıradaki (platform üzerinde) |
