# Spring Thread & Shutdown Lab

**Java thread'leri ve Spring Boot'un kapanışı, testlerle kanıtlanarak:** interrupt neyi uyandırır neyi uyandıramaz, `catch` içinde bayrak neden geri konur, `volatile` ve daemon ne işe yarar, kendi `ThreadPoolExecutor`'ın nasıl sağlam yazılır, SIGTERM geldiğinde Spring neyi hangi sırayla kapatır, Kubernetes'te kapanış bütçesi nasıl hesaplanır.

> Bu bir challenge değil, bir laboratuvar. Çıkış noktası gerçek bir kod: geçmiş fiyatları paralel çeken bir `HistoricalPriceTaskExecutor`. Lab o sınıfı sağlamlaştırıyor, etrafındaki her kavramı da çalışan bir testle gösteriyor.

---

## Nasıl okunmalı?

1. **[docs/01-thread-ve-interrupt.md](docs/01-thread-ve-interrupt.md)**: Interrupt'ı alan thread'in gözünden. Hangi beklemenin interrupt'a nasıl cevap verdiği (10 durum), `InterruptedException` neden var, bayrağı geri koymak, `volatile`, daemon.
2. **[docs/02-executor-ve-havuz.md](docs/02-executor-ve-havuz.md)**: `ThreadPoolExecutor` parametreleri, doyma, `PriceTask` ile iki future'ı bağlamak, HTTP istemcisinin interrupt'ı duyup duymaması, MDC, metrikler, `destroy()`.
3. **[docs/03-spring-boot-kapanis.md](docs/03-spring-boot-kapanis.md)**: SIGTERM → readiness → `ContextClosedEvent` → lifecycle fazları → `destroy`. `server.shutdown`, Spring executor'larının üç kapanış modu, virtual thread'ler, Kubernetes, kapanış bütçesi ve 10 soruluk kendini test et.

## Senaryolar

| # | Senaryo | Gerçek hayattan | Kod · Test |
|---|---|---|---|
| 1 | **Interrupt neyi uyandırır?** | "Pod kapanırken neden bu thread durmadı?" | [`InterruptBehaviorTest`](app/src/test/java/io/paramix/threadlab/concurrency/InterruptBehaviorTest.java) (12) |
| 2 | **Interrupt'ı yutmak / geri koymak** | Kapanmayan döngü, `catch (Exception e)` | [`InterruptHandlingTest`](app/src/test/java/io/paramix/threadlab/concurrency/InterruptHandlingTest.java) (4) |
| 3 | **Daemon** | JVM neden kapanmıyor / iş neden yarıda kaldı | [`DaemonThreadTest`](app/src/test/java/io/paramix/threadlab/concurrency/DaemonThreadTest.java) (3, ayrı JVM süreci) |
| 4 | **Sağlam özel havuz** | Portföy için 30 sembolün fiyatını paralel çek | [`pricing/HistoricalPriceTaskExecutor`](app/src/main/java/io/paramix/threadlab/pricing/HistoricalPriceTaskExecutor.java) · [`HistoricalPriceTaskExecutorTest`](app/src/test/java/io/paramix/threadlab/pricing/HistoricalPriceTaskExecutorTest.java) (9) |
| 5 | **Interrupt HTTP çağrısını keser mi?** | Zaman aşımında worker hemen boşa çıkıyor mu | [`pricing/PriceClient`](app/src/main/java/io/paramix/threadlab/pricing/PriceClient.java) · [`PriceClientInterruptTest`](app/src/test/java/io/paramix/threadlab/pricing/PriceClientInterruptTest.java) (3) |
| 6 | **Fan-out uç noktası** | Yavaş ve hatalı semboller listenin geri kalanını bekletmesin | [`pricing/PortfolioPriceService`](app/src/main/java/io/paramix/threadlab/pricing/PortfolioPriceService.java) · [`PriceEndpointTest`](app/src/test/java/io/paramix/threadlab/pricing/PriceEndpointTest.java) (1) |
| 7 | **`@Async` + MDC** | Arka plan işinin log'unda `requestId` olsun | [`async/`](app/src/main/java/io/paramix/threadlab/async) · [`AsyncMdcTest`](app/src/test/java/io/paramix/threadlab/async/AsyncMdcTest.java) (2) |
| 8 | **Spring executor'larının kapanış modları** | `await-termination` verdim ama kimse beklemiyor | [`SpringExecutorShutdownTest`](app/src/test/java/io/paramix/threadlab/lifecycle/SpringExecutorShutdownTest.java) (4) |
| 9 | **Kapanış sırası** | `@PreDestroy`'da kullandığım bean çoktan kapanmış mı? | [`lifecycle/`](app/src/main/java/io/paramix/threadlab/lifecycle) · [`ShutdownOrderTest`](app/src/test/java/io/paramix/threadlab/lifecycle/ShutdownOrderTest.java) (1) |
| 10 | **Graceful vs immediate** | Deploy sırasında kullanıcı 502/bağlantı hatası görüyor | [`web/SlowController`](app/src/main/java/io/paramix/threadlab/web/SlowController.java) · [`GracefulShutdownTest`](app/src/test/java/io/paramix/threadlab/lifecycle/GracefulShutdownTest.java) (2) |
| 11 | **Gerçek süreçte SIGTERM** | Kapanış günlüğünü kendi gözünle gör | [`scripts/shutdown-demo.sh`](scripts/shutdown-demo.sh) |
| 12 | **Kubernetes** | preStop, grace süresi, probe'lar, bütçe | [`k8s/`](k8s) · [`app/Dockerfile`](app/Dockerfile) |

### Akılda kalacak tek cümleler

1. **Interrupt** bir rica. Thread ancak bekliyorsa ya da bayrağa bakıyorsa duyar. Klasik soket okuması duymaz, timeout şart.
2. **`InterruptedException`'ı** ya fırlat ya da `Thread.currentThread().interrupt()` ile geri koy. Yutma.
3. **`CompletableFuture.cancel(true)`** thread'i interrupt etmez. `FutureTask.cancel(true)` eder.
4. **Havuz** sırası core → kuyruk → max → red. Sınırsız kuyrukta max hiç kullanılmaz.
5. **`CallerRunsPolicy`** havuz kapalıyken görevi sessizce atar. Future hiç bitmez.
6. **Daemon** sadece "JVM beni beklemesin" demek. Düzgün kapanış `destroy()`'un işi.
7. **Spring** önce trafiği keser (readiness), sonra web isteklerini bitirir, sonra executor'ları, en son bean'leri yok eder.
8. **`await-termination: true`** süre olmadan hiçbir şeyi beklemez.
9. **Kapanış fazları toplanır.** `terminationGracePeriodSeconds` en kötü toplamdan büyük olmalı, yoksa SIGKILL.
10. **İstemcisi vazgeçmiş istek** de graceful shutdown'u bekletir. Sunucu tarafındaki işlere de timeout ver.

## Hızlı başlangıç

Java 21 ve Maven yeterli. Docker gerekmez.

```bash
cd app && mvn test
```

```bash
cd app && mvn spring-boot:run
```

Başka bir terminalde:

```bash
curl -s -H 'X-Request-Id: demo-1' 'localhost:8080/api/prices?symbols=BTC,ETH,SLOW-XRP,FAIL-DOGE&date=2026-12-01'
```

```json
{"date":"2026-12-01","prices":[
  {"symbol":"BTC","price":6643.20,"status":"OK","error":null},
  {"symbol":"ETH","price":6932.00,"status":"OK","error":null},
  {"symbol":"SLOW-XRP","price":null,"status":"TIMEOUT","error":"price call exceeded its time limit"},
  {"symbol":"FAIL-DOGE","price":null,"status":"ERROR","error":"InternalServerError"}],
 "elapsedMs":2003}
```

`SLOW-` ile başlayan semboller sahte fiyat serviste 30 sn bekler, `FAIL-` ile başlayanlar 500 döner. Çağrı zaman aşımı 2 sn.

```bash
curl -s -H 'X-Request-Id: demo-2' localhost:8080/api/reports
```

`{"name":"daily","thread":"task-1","requestId":"demo-2"}` döner: `@Async` iş Boot'un havuzunda, çağıranın `requestId`'siyle çalıştı.

```bash
curl -s 'localhost:8080/api/slow?ms=5000'
```

Bu istek sürerken uygulamayı Ctrl+C ile kapatırsan isteğin bittiğini, kapanış günlüğünü (`[shutdown-journal]` satırları) ve sırayı görürsün.

```bash
curl -s localhost:8080/actuator/prometheus | grep 'name="historical-price"'
```

### Kapanışı gerçek bir süreçte izlemek

```bash
./scripts/shutdown-demo.sh
```

```bash
SLOW_DELAY=4s ./scripts/shutdown-demo.sh
```

```bash
./scripts/shutdown-demo.sh immediate
```

Script uygulamayı başlatır, uzun bir istek ve bir fiyat isteği gönderir, SIGTERM yollar ve kapanış günlüğünü basar. Bu ortamda alınan çıktılar:

| Çalıştırma | İstekler | Süreç kapanma süresi | Neden |
|---|---|---|---|
| Varsayılan (`SLOW_DELAY=30s`) | ikisi de HTTP 200 | **20,4 sn** | Çağıranın vazgeçtiği `SLOW-XRP` isteği sunucuda hâlâ uyuyor. Graceful faz 20 sn'lik sınırına kadar onu bekledi ([03 §7](docs/03-spring-boot-kapanis.md#7-labda-bulunan-bir-tuzak-vazgeçilmiş-istek-de-devam-eden-istektir)) |
| `SLOW_DELAY=4s` | ikisi de HTTP 200 | **3,5 sn** | Bekleyen istek kalmayınca graceful faz hemen bitti |

### Kubernetes

```bash
docker build -t paramix/spring-thread-shutdown-lab:0.1.0 app
```

```bash
kubectl apply -k k8s
```

`terminationGracePeriodSeconds: 75`, `preStop` 10 sn, readiness/liveness probe'ları ve bir `PodDisruptionBudget` içerir. Bütçenin hesabı [03 §6](docs/03-spring-boot-kapanis.md#6-kapanış-bütçesi)'da.

## Test sonuçları

41 test, 10 sınıf. `mvn -q -B test` art arda 5 kez çalıştırıldı, 5'i de yeşil. Ortam: Linux, JDK 21, Spring Boot 3.5.6.

| Sınıf | Test | Ne kanıtlıyor |
|---|---|---|
| `InterruptBehaviorTest` | 12 | sleep, park, lock, wait, synchronized, socket (platform/virtual), NIO, future iptali, havuzun bayrağı temizlemesi |
| `InterruptHandlingTest` | 4 | Yutulan interrupt döngüyü durduramaz, geri konan durdurur |
| `DaemonThreadTest` | 3 | Daemon thread'de `finally` çalışmaz. `setDaemon` sadece canlıyken hata verir |
| `HistoricalPriceTaskExecutorTest` | 9 | Zaman aşımı worker'ı interrupt eder, kapalı havuz hızlı hata verir, kuyruktaki future'lar tamamlanır |
| `PriceClientInterruptTest` | 3 | JDK istemcisi interrupt ile < 1 sn'de boşalır, `HttpURLConnection` read timeout'u bekler |
| `PriceEndpointTest` | 1 | Yavaş ve hatalı semboller < 1,5 sn'de TIMEOUT/ERROR olarak döner |
| `AsyncMdcTest` | 2 | `@Async` MDC'yi taşır, Boot'un executor'ı yerinde |
| `SpringExecutorShutdownTest` | 4 | Üç kapanış modu ve faz zaman aşımında interrupt |
| `ShutdownOrderTest` | 1 | readiness → event → lifecycle → `@PreDestroy` → `destroy` → `destroyMethod` sırası |
| `GracefulShutdownTest` | 2 | Graceful'da istek biter, immediate'te kesilir |

**Doğrulanmadı:** Bu ortamda Docker daemon'u ve Kubernetes kümesi yoktu. `Dockerfile` ve `k8s/` manifest'leri yazıldı ama derlenip çalıştırılmadı. Shutdown script'i ve bütün testler gerçek bir JVM'de çalıştı.

## Klasör yapısı

```
app/                     Spring Boot uygulaması (Java 21, Boot 3.5.6)
  src/main/java/io/paramix/threadlab/
    pricing/             HistoricalPriceTaskExecutor, PriceClient, fan-out, sahte fiyat servisi
    async/               @Async + MDC
    scheduling/          @Scheduled örneği
    lifecycle/           ShutdownJournal, SmartLifecycle ve destroy sırası örnekleri
    web/                 RequestIdFilter, yavaş uç nokta
  src/test/java/...      41 test
docs/                    01 interrupt · 02 executor · 03 Spring Boot kapanışı
design/                  Mermaid çizimleri (kapanış sırası, PriceTask)
k8s/                     Namespace, Deployment, Service, PDB (kustomize)
scripts/shutdown-demo.sh SIGTERM gösterimi
```
