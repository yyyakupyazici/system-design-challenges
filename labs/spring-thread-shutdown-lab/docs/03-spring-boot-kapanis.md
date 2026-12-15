# 03 · Spring Boot kapanırken ne olur?

Spring Boot 3.5.6 / Spring Framework 6.2.11 kaynak kodundan doğrulandı. Sıra testle kanıtlı: [`ShutdownOrderTest`](../app/src/test/java/io/paramix/threadlab/lifecycle/ShutdownOrderTest.java), [`GracefulShutdownTest`](../app/src/test/java/io/paramix/threadlab/lifecycle/GracefulShutdownTest.java), [`SpringExecutorShutdownTest`](../app/src/test/java/io/paramix/threadlab/lifecycle/SpringExecutorShutdownTest.java). Çizim: [`design/shutdown-sequence.mmd`](../design/shutdown-sequence.mmd).

## 1. SIGTERM'den JVM'in durmasına

```
SIGTERM
 └─ JVM shutdown hook'larını başlatır → Spring'in hook'u: context.close()
     1. readiness = REFUSING_TRAFFIC          (Kubernetes artık trafik yollamasın)
     2. ContextClosedEvent yayınlanır         (executor'lar kapanış moduna geçer, §3)
     3. SmartLifecycle bean'leri durdurulur, fazı büyükten küçüğe, her faz ≤ timeout-per-shutdown-phase
          Integer.MAX_VALUE / 2   Spring executor ve scheduler'ları (çalışan işi bekler, §3)
          DEFAULT_PHASE - 512     lab'daki InboundConsumer (ör. Kafka/RabbitMQ dinleyicisi)
          DEFAULT_PHASE - 1024    web sunucusu graceful shutdown: yeni istek yok, devam edenler biter
          DEFAULT_PHASE - 2048    web sunucusu stop
     4. Singleton bean'ler yok edilir, bağımlılığın TERSİ sırayla
          her bean için: @PreDestroy → DisposableBean.destroy() → destroyMethod
     5. hook biter → JVM durur: kalan BÜTÜN thread'ler kesilir (daemon olsun olmasın)
```

`DEFAULT_PHASE = Integer.MAX_VALUE`. Büyük faz önce durur. Executor fazı (`MAX/2`) sayıca küçük görünür ama web fazlarından (`MAX-1024`, `MAX-2048`) çok daha küçük olduğu için **en son** durur. Böylece devam eden HTTP istekleri `@Async` işlerini hâlâ verebilir.

Lab'ı çalıştırınca bu sıra kapanış günlüğünde görünüyor ([`ShutdownJournal`](../app/src/main/java/io/paramix/threadlab/lifecycle/ShutdownJournal.java)):

```
readiness REFUSING_TRAFFIC
ContextClosedEvent
InboundConsumer.stop() phase=DEFAULT_PHASE-512
(tomcat) Commencing graceful shutdown. Waiting for active requests to complete
slow request finished
(tomcat) Graceful shutdown complete
ReportJob @PreDestroy (AuditWriter still alive: true)   ← ReportJob, AuditWriter'a bağımlı: önce o yok edilir
AuditWriter @PreDestroy
AuditWriter DisposableBean.destroy()
AuditWriter destroyMethod close()
HistoricalPriceTaskExecutor.destroy()
```

## 2. Web isteği: `server.shutdown`

| `server.shutdown` | Devam eden istek | Test |
|---|---|---|
| `graceful` (Boot 3.4+ varsayılanı) | Biter, cevabını alır. Faz süresi (`spring.lifecycle.timeout-per-shutdown-phase`, Boot varsayılanı 30 sn) dolarsa kesilir | `gracefulShutdownLetsTheInFlightRequestFinish` |
| `immediate` | Bağlantı kesilir, istemci `IOException` alır | `immediateShutdownCutsTheInFlightRequest` |

## 3. Spring executor'ları (`@Async`, `@Scheduled`)

Boot'un `applicationTaskExecutor`'ı (`ThreadPoolTaskExecutor`) ve `taskScheduler`'ı iki farklı modda kapanır:

| Ayar | ContextClosedEvent'te | Lifecycle fazında (`MAX/2`) | `destroy()`'da | Test |
|---|---|---|---|---|
| **Varsayılan** (`await-termination: false`) | Kapanışa hazırlanır. `ThreadPoolTaskExecutor` yeni görev almaya devam eder (`strictEarlyShutdown` hariç). Scheduler yeni tetiklemeyi durdurur | **Çalışan** görevlerin bitmesini bekler, en fazla faz süresi kadar | `shutdownNow()`: kalanı interrupt eder, kuyruktakileri iptal eder | `byDefaultTheLifecyclePhaseWaitsForTheRunningTask`, `byDefaultATaskThatOutlivesThePhaseTimeoutIsInterrupted` |
| `await-termination: true`, süre **yok** | Hiçbir şey ("late shutdown") | Beklemez | `shutdown()` ama beklemez: `close()` hemen döner, görevler JVM durana kadar arkada sürer | `awaitTerminationWithoutAPeriodDoesNotBlockClose` |
| `await-termination: true` + `await-termination-period` (lab'ın ayarı) | Hiçbir şey ("late shutdown") | Beklemez | `shutdown()` + kuyruk dahil hepsinin bitmesini **süre kadar** bekler | `awaitTerminationWithAPeriodBlocksCloseUntilTheQueueIsDrained` |

Dikkat edilecekler:

- "Süre yok" modu bir tuzak: ayar adı "bekle" diyor ama kimse beklemiyor. Bir süre ver.
- Lab'ın modunda executor `destroy()`'a kadar yeni görev kabul eder. Son HTTP isteklerinin verdiği `@Async` işleri kaybolmaz, ama bekleme süresine sığmaları gerekir.
- Kendi `ThreadPoolExecutor`'ın (`HistoricalPriceTaskExecutor`) bu mekanizmaların hiçbirine dahil değil. Kapanışı tamamen senin `destroy()`'una bağlı ([02](02-executor-ve-havuz.md#kapanış-destroy)).

## 4. Virtual thread'ler

`spring.threads.virtual.enabled=true` ile Tomcat istekleri ve `@Async` virtual thread'de çalışır (Boot `SimpleAsyncTaskExecutor` kullanır).

- Havuz yok, kuyruk yok, sınır yok. Bulkhead istiyorsan `spring.task.execution.simple.concurrency-limit` ver.
- Virtual thread'ler her zaman daemon. JVM onları beklemez.
- Soket okuması interrupt'ı duyar (`SocketException: Closed by interrupt`, [01 §2](01-thread-ve-interrupt.md#2-hangi-bekleme-interrupta-nasıl-cevap-verir)).
- `SimpleAsyncTaskExecutor` kapanışta ancak `taskTerminationTimeout` verilmişse bekler. Boot bunu aynı ayardan doldurur: `spring.task.execution.shutdown.await-termination=true` iken `await-termination-period` değeri (`TaskExecutorConfigurations`, Boot 3.5). Bu lab virtual thread'leri kapalı tutuyor. Açıp kapanışı denemek iyi bir alıştırma.

## 5. Kubernetes

```
kubectl delete pod / rollout
 ├─ Pod "Terminating" olur. Aynı anda, birbirinden habersiz:
 │    a) Endpoint controller pod'u Service'ten çıkarır → kube-proxy / ingress'e yayılması saniyeler sürer
 │    b) kubelet preStop hook'u çalıştırır, sonra SIGTERM gönderir
 └─ terminationGracePeriodSeconds (varsayılan 30, preStop DAHİL) dolarsa: SIGKILL
```

- **preStop sleep** neden var: (a) ile (b) yarışıyor. Uygulama SIGTERM'i alıp yeni bağlantı reddetmeye başladığında, bazı yük dengeleyiciler hâlâ bu pod'a trafik yollayabilir. 5–10 sn beklemek yayılmaya zaman tanır. İmajda `sh` olmalı. Kubernetes 1.30+ `preStop: sleep: {seconds: 10}` biçimini de destekliyor.
- **Readiness**: Boot kapanışın ilk adımında readiness'i `REFUSING_TRAFFIC` yapar. Probe'un aralığı (lab'da 5 sn) bunu görmek için gereken süreyi belirler.
- **SIGKILL** (grace dolarsa, `OOMKilled`, `kill -9`): hiçbir hook, `finally` ya da `destroy()` çalışmaz. Kapanışa güvenme, işlerini **idempotent** ve yeniden denenebilir yap.
- `Dockerfile` `ENTRYPOINT ["java", ...]` exec biçiminde. Böylece `java` PID 1 olur ve SIGTERM'i doğrudan alır.

## 6. Kapanış bütçesi

Fazlar **ardışık**, süreleri toplanır. Lab ayarlarıyla en kötü durum:

| Adım | Süre | Ayar |
|---|---|---|
| preStop | 10 sn | `k8s/30-app.yaml` |
| Web graceful fazı | ≤ 20 sn | `spring.lifecycle.timeout-per-shutdown-phase` |
| Executor lifecycle fazı | 0 (late shutdown modunda beklemez) | `await-termination: true` |
| `applicationTaskExecutor` destroy | ≤ 15 sn | `spring.task.execution.shutdown.await-termination-period` |
| `taskScheduler` destroy | ≤ 15 sn | `spring.task.scheduling.shutdown.await-termination-period` |
| `HistoricalPriceTaskExecutor` destroy | ≤ 10 + 1 sn | `historical-price.executor.shutdown-timeout` |
| **Toplam** | **≤ 71 sn** | → `terminationGracePeriodSeconds: 75` |

Gerçekte havuzlar SIGTERM'den beri paralel çalışıp boşaldığı için bekleme çoğu zaman bundan çok kısa. Ama grace süresini en kötü duruma göre ver: aşılırsa SIGKILL gelir ve yukarıdaki her şey boşa gider. (Sohbette bir ara "30 + 10 = 40 sn" demiştim. Önceki fazları da sayınca en kötü durum 30 + 30 + 10 gibi toplamlar çıkar.)

## 7. Lab'da bulunan bir tuzak: vazgeçilmiş istek de "devam eden istek"tir

[`scripts/shutdown-demo.sh`](../scripts/shutdown-demo.sh) ilk çalıştırmada **20,4 sn**'de kapandı. Uzun istek 3 sn'de bitmişti. Sebep:

1. `/api/prices?symbols=BTC,ETH,SLOW-XRP` → `SLOW-XRP` için sahte fiyat servisine (aynı uygulama) HTTP çağrısı yapılır.
2. 2 sn'de çağıran taraf zaman aşımına uğrar, worker interrupt edilir, JDK istemcisi isteği iptal eder. Çağıranın işi bitti.
3. Ama **sunucu tarafında** sahte servisin handler'ı hâlâ 30 sn uyuyor. Tomcat için bu devam eden bir istek.
4. Graceful faz onu bekler, 20 sn'lik faz süresi dolar, sonra kesilir.

`SLOW_DELAY=4s` ile aynı senaryo 3,5 sn'de kapandı. Üretimdeki karşılığı: istemcisi çoktan vazgeçmiş (timeout, iptal, kapanan sekme) ama sunucuda hâlâ çalışan bir istek kapanışı faz süresi kadar uzatır. Sunucu tarafındaki işlere de kendi zaman aşımlarını ver (sorgu timeout'u, istemci timeout'u). Graceful shutdown ancak onlar kadar hızlı biter.

## 8. Kendini test et

1. `@PreDestroy`, `DisposableBean.destroy()` ve `@Bean(destroyMethod)` aynı bean'de varsa hangi sırayla çalışır?
2. B bean'i A'ya bağımlı. Kapanışta hangisi önce yok edilir, neden?
3. `server.shutdown=graceful` iken bir istek 45 sn sürüyor, faz süresi varsayılan. Ne olur?
4. `@Async` işi HTTP isteği bittikten sonra hâlâ çalışıyor. Varsayılan ayarlarda kapanış onu bekler mi? En fazla ne kadar?
5. `spring.task.execution.shutdown.await-termination=true` verdin ama süre vermedin. `close()` ne kadar sürer, görev ne olur?
6. Kendi `ThreadPoolExecutor`'ını `@Bean` yaptın ama `destroy()` yazmadın. Thread'ler daemon değil. JVM SIGTERM'de durur mu?
7. `terminationGracePeriodSeconds: 30`, preStop 10 sn, faz süresi 30 sn. Uzun bir istek varsa ne olur?
8. Pod OOMKilled oldu. Hangi kapanış kodu çalıştı?
9. Executor'ların lifecycle fazı neden web sunucusununkinden sonra?
10. Kapanış 20 sn sürüyor ama bütün istekler 1 sn'de bitiyor. Nereye bakarsın? (İpucu: §7.)

<details>
<summary>Cevaplar</summary>

1. `@PreDestroy` → `destroy()` → `destroyMethod`.
2. Önce B. A'yı kullanan B kapanırken A'nın hâlâ ayakta olması gerekir (`ReportJob` → `AuditWriter`).
3. 30 sn sonra graceful faz zaman aşımına uğrar, web sunucusu durdurulur, istek kesilir.
4. Evet. Executor fazında çalışan görev en fazla `timeout-per-shutdown-phase` kadar beklenir, sonra `destroy()`'da interrupt edilir.
5. Hemen döner. Görev JVM durana kadar arkada sürer, sonra kesilir.
6. Durur. Shutdown hook'lar bitince JVM daemon bayrağına bakmadan durur. Ama görevler yarıda kalır, kimse beklemez. (Spring, `ExecutorService` tipindeki `@Bean`'ler için `shutdown` metodunu tahmin edip çağırır. Kuyruktakiler yine de beklenmez.)
7. 10 sn preStop + 20 sn graceful'dan sonra grace biter, SIGKILL gelir. Executor ve `destroy()` adımları hiç çalışmaz.
8. Hiçbiri. SIGKILL.
9. Devam eden HTTP istekleri `@Async` görevi verebilsin, verdikleri de bitebilsin.
10. Sunucu tarafında hâlâ çalışan, istemcisinin vazgeçtiği bir isteğe. Thread dump (`/actuator/threaddump`) hangi Tomcat thread'inin nerede beklediğini gösterir.

</details>
