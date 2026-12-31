# Challenge Index

| # | Tarih | Konu | Kategori | Zorluk | Klasör |
|---|-------|------|----------|--------|--------|
| 001 | 2026-10-15 | Çok kiracılı dağıtık rate limiter (token bucket, Redis Lua, kural yayılımı) | Klasik | ⭐⭐⭐ Orta | [challenges/001-multi-tenant-rate-limiter](challenges/001-multi-tenant-rate-limiter/) |
| 004 | 2026-10-29 | Çok kanallı bildirim platformu (öncelikli topic'ler, router, öncelikli sağlayıcı kotası, idempotent teslimat) | Klasik | ⭐⭐⭐⭐ Orta-İleri | [challenges/004-multi-channel-notification-platform](challenges/004-multi-channel-notification-platform/) |
| 005 | 2026-11-05 | Kurumsal LLM Gateway (bütçe rezervasyonu, prompt caching, exact + semantic cache, PII maskeleme, gizli veri → kendi GPU) | AI | ⭐⭐⭐⭐ Orta-İleri | [challenges/005-llm-gateway](challenges/005-llm-gateway/) |
| 007 | 2026-11-07 | Gerçek zamanlı mesajlaşma ve presence (WebSocket gateway, Redis rehber + Pub/Sub, sohbet başına seq, idempotent gönderim, outbox + Kafka fan-out, senkron; para isteği ayrı servis + olaylardan kart) | Klasik | ⭐⭐⭐⭐⭐ İleri | [challenges/007-realtime-messaging](challenges/007-realtime-messaging/) |
| 008 | 2026-11-11 | Provizyon servisi ve gerçek idempotency (fiat + kripto hold, tek tx idempotency + savepoint, UUIDv7 key + günlük partition, iş seviyesi tekillik, çekim worker'ı lease + fencing, outbox → Kafka, inbox ile tekrar teslim / çelişki ayrımı, DLT, ledger + mutabakat) | Klasik | ⭐⭐⭐⭐ Orta-İleri | [challenges/008-provision-idempotency](challenges/008-provision-idempotency/) |

## Lab'lar

Belirli bir teknolojiyi bütün kullanım senaryolarıyla, temelinden ele alan çalışmalar.

| Lab | Tarih | Konu | Klasör |
|---|---|---|---|
| Redis Architect Lab | 2026-11-06 | Redis'i mimar gözüyle: atomiklik (tek komut, Lua, MULTI, WATCH), 14 senaryo (cache, kilit + fencing, rate limit ×3, idempotency, flash sale stok, liderlik, gecikmeli kuyruk, Streams + DLQ, Pub/Sub, oturum, HLL/Bitmap/Geo, sıcak key, cluster), k8s'te 6 düğümlü Redis Cluster, gerçek failover ölçümü | [labs/redis-architect-lab](labs/redis-architect-lab/) |
| Raft & etcd Lab | 2026-11-16 | Raft'ı ve PostgreSQL yüksek erişilebilirliğini canlı görmek: 3 düğümlü etcd (log replikasyonu, lider seçimi, term, çoğunluk kaybı), lease / compare-and-set / watch, 4 PostgreSQL + senkron replikasyon, Spring Boot ile mini-Patroni (fencing, promote, senkron standby yönetimi), İstanbul yanıyor (RPO 0), split-brain, `ANY 1` tuzağı, read-your-writes. 012'nin laboratuvarı | [labs/raft-etcd-lab](labs/raft-etcd-lab/) |
| Spring Thread & Shutdown Lab | 2026-12-15 | Java thread'leri ve Spring Boot kapanışı, 41 testle: interrupt neyi uyandırır (sleep, park, lock, wait, synchronized, socket, NIO), bayrağı geri koymak, volatile, daemon, sağlam bir `ThreadPoolExecutor` (PriceTask, zaman aşımında interrupt, doyma, metrikler), HTTP istemcisinin interrupt'ı duyması, `@Async` + MDC, SIGTERM → readiness → lifecycle fazları → destroy sırası, Spring executor'larının kapanış modları, Kubernetes kapanış bütçesi | [labs/spring-thread-shutdown-lab](labs/spring-thread-shutdown-lab/) |
| Java Map Lab | 2026-12-23 | `java.util.Map`'in az bilinen metotları ve tuzakları, 107 testle: null'ın tutarsız yorumu (`getOrDefault`, `putIfAbsent`, `merge`), `compute*`'ta null = sil, canlı view'lar, `Map.of` ve `Collectors.toMap` bombaları, kapasite, anahtar sözleşmesi, `SequencedMap`, `NavigableMap` range view'ları, tek thread'de CME, `ConcurrentHashMap`'te check-then-act ve `computeIfAbsent` bin kilidi. Bileşenler: LRU cache, consistent hashing, fiyat tarifesi, inverted index, memoizer, flash sale stoğu, kayan pencere | [labs/java-map-lab](labs/java-map-lab/) |
| PostgreSQL View & Materialized View Lab | 2026-12-29 | PostgreSQL view'leri ve materialized view'leri Spring Boot + JPA ile: `@Immutable` entity'ler, Flyway ile view yönetimi, `security_invoker` / `security_barrier`, güncellenebilir view ve `WITH CHECK OPTION`, `INSTEAD OF` trigger, materialized view bayatlığı, `REFRESH ... CONCURRENTLY` ve zamanlanmış yenileme | [labs/postgres-views-lab](labs/postgres-views-lab/) |
| JPQL Lab | 2026-12-31 | JPQL ve Hibernate 6 HQL'i A'dan Z'ye, 112 testle (H2 + PostgreSQL 16): entity vs tablo, parametreler ve SQL injection, NULL mantığı, join türleri ve N+1, fetch + WHERE tuzağı, MultipleBagFetchException, projection ve aggregation, subquery ve NOT IN + NULL, window function, CTE, recursive CTE, union + order by tuzağı, bulk yazma ve persistence context, `@Version`, kilitler, Spring Data (derived, projection, EntityGraph, keyset Window, Specification, Criteria), performans, SQL'i gösteren JPQL playground | [labs/jpql-lab](labs/jpql-lab/) |

## Eğitim yolları

| Yol | Başlangıç | Konu | Klasör |
|---|---|---|---|
| Canlı Sistem Ustalığı | 2026-12-03 | Kubernetes + outbox/Debezium + Kafka + PostgreSQL + gRPC sistemini üretimde ayakta tutmak: 10 modül (Kafka consumer, PostgreSQL performansı, CDC, gRPC, cache, dayanıklılık, Kubernetes, tutarlılık, gözlemlenebilirlik, canlıya çıkış). Laboratuvar: [labs/kafka-pg-lab](labs/kafka-pg-lab/) | [tracks/canli-sistem-ustaligi](tracks/canli-sistem-ustaligi/) |
