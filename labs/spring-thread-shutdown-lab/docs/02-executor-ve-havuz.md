# 02 · Kendi havuzun: `HistoricalPriceTaskExecutor`

Kod: [`HistoricalPriceTaskExecutor`](../app/src/main/java/io/paramix/threadlab/pricing/HistoricalPriceTaskExecutor.java) · Test: [`HistoricalPriceTaskExecutorTest`](../app/src/test/java/io/paramix/threadlab/pricing/HistoricalPriceTaskExecutorTest.java), [`PriceClientInterruptTest`](../app/src/test/java/io/paramix/threadlab/pricing/PriceClientInterruptTest.java), [`PriceEndpointTest`](../app/src/test/java/io/paramix/threadlab/pricing/PriceEndpointTest.java)

## Ne işe yarar?

Portföy ekranı 30 sembolün geçmiş fiyatını istiyor. Her biri yavaş bir dış servise bir HTTP çağrısı. Sırayla yaparsan 30 × 200 ms = 6 sn. Paralel yaparsan ≈ en yavaşı kadar. [`PortfolioPriceService`](../app/src/main/java/io/paramix/threadlab/pricing/PortfolioPriceService.java) bu fan-out'u yapıyor.

Neden Boot'un `applicationTaskExecutor`'ı değil de ayrı bir havuz?

- **Bölme (bulkhead):** fiyat servisi yavaşlarsa sadece bu havuz dolar. `@Async` raporlar, e-postalar etkilenmez.
- **Sınır:** Boot'un havuzunun kuyruğu varsayılan olarak sınırsız (`Integer.MAX_VALUE`). Burada kuyruk 500, dolunca geri basınç var.
- **Ayrı metrik:** `executor.*{name=historical-price}` ile bu havuzun ne kadar dolduğunu ayrıca görürsün.

Sınıf bilerek `Executor` arayüzünü **uygulamıyor**. Uygulasaydı Boot'un `@ConditionalOnMissingBean(Executor.class)` koşulu yüzünden `applicationTaskExecutor` hiç oluşmazdı ve `@Async` bu havuza kayardı. `AsyncMdcTest.bootsExecutorIsStillThereBecauseThePriceExecutorIsNotAnExecutorBean` bunu koruyor.

## `ThreadPoolExecutor` parametreleri

```java
new ThreadPoolExecutor(
        poolSize,                               // core
        poolSize,                               // max
        60L, TimeUnit.SECONDS,                  // keepAlive
        new ArrayBlockingQueue<>(queueCapacity),
        runnable -> new WorkerThread(runnable, NAME + "-" + n, this),
        this::onRejected);
executor.allowCoreThreadTimeOut(true);
```

Yeni görev geldiğinde sıra **core → kuyruk → max → red**:

1. Çalışan thread sayısı `core`'dan azsa **yeni thread** açılır (boşta thread olsa bile).
2. Değilse görev **kuyruğa** girer.
3. Kuyruk doluysa ve thread sayısı `max`'tan azsa yeni thread açılır.
4. O da doluysa **reddedilir** → `RejectedExecutionHandler`.

Tuzak: `max > core` iken kuyruk sınırsızsa 3. adıma hiç gelinmez, havuz asla `core`'un üstüne çıkmaz. Bu yüzden burada `core = max`: sabit boyutlu havuz, sınırlı kuyruk.

`allowCoreThreadTimeOut(true)`: core thread'ler de 60 sn boşta kalınca kapanır. Havuz sıfır thread'le başlar ve trafik yokken sıfıra iner. Gün içinde arada bir kullanılan bir havuz için uygun. Yoğun trafikte thread'ler sürekli canlı kalır, fark etmez.

## Doyunca ne olur?

Havuz ve kuyruk doluysa `onRejected` çalışır:

- Havuz **kapatılmışsa** → `RejectedExecutionException`. Orijinal kodda `CallerRunsPolicy` vardı. O politika havuz kapalıyken görevi **sessizce atar**, dönen `CompletableFuture` hiç tamamlanmaz ve çağıran sonsuza kadar bekler (`failsFastAfterShutdownInsteadOfReturningAFutureThatNeverCompletes`).
- Değilse görev **çağıranın thread'inde** çalışır (geri basınç: Tomcat thread'i yavaşlar, yeni istek almaz). Kaç kez olduğu `executor.caller.runs` sayacında (`runsOnCallerThreadWhenSaturatedAndCountsIt`).

## `PriceTask`: iki future'ı birbirine bağlamak

Akış çizimi: [`design/price-task.mmd`](../design/price-task.mmd)

Sorun: çağırana `CompletableFuture` vermek istiyorsun (zincirleme, `orTimeout`, `allOf`), ama `CompletableFuture.cancel(true)` çalışan thread'i **interrupt etmez** ([01 §7](01-thread-ve-interrupt.md#7-completablefuturecanceltrue-interrupt-etmez)). Zaman aşımı olur, çağıran devam eder, ama worker 30 sn boyunca cevap vermeyen servisi beklemeye devam eder ve havuz dolar.

Çözüm: havuza bir `FutureTask` ver (o interrupt edebilir), çağırana bir `CompletableFuture`, ikisini iki yönden bağla:

| Olay | Ne olur |
|---|---|
| Supplier biter | `result.complete(value)` |
| Supplier hata atar | `result.completeExceptionally(t)` |
| `result` zaman aşımına uğrar ya da iptal edilir | `whenComplete` → `task.cancel(true)`: kuyruktaysa hiç çalışmaz, çalışıyorsa worker interrupt edilir |
| Görev kuyruktayken `result` zaten bitmişse | gövde ilk satırda döner, supplier hiç çağrılmaz (`cancellingQueuedFutureMeansSupplierNeverRuns`) |
| `shutdownNow` başlamamış görevi iptal eder | `done()` → `result.completeExceptionally(CancellationException)` (`destroyCompletesQueuedFuturesWhenTimeoutExpires`) |

Sonuç: **dönen future her durumda tamamlanır.** Çağıranın "sonsuza kadar bekleme" ihtimali kalmaz.

## Interrupt gerçekten thread'i kurtarır mı? İstemciye bağlı

`timeoutFailsFutureAndInterruptsWorker`, worker'ın interrupt edildiğini gösteriyor. Ama worker bir HTTP çağrısında bekliyorsa, kurtulup kurtulmaması istemciye bağlı ([`PriceClientInterruptTest`](../app/src/test/java/io/paramix/threadlab/pricing/PriceClientInterruptTest.java), cevap vermeyen bir sunucuya karşı):

| İstemci (`price-service.client-type`) | Interrupt gelince | Worker ne zaman boşa çıkar? |
|---|---|---|
| `JDK` (`JdkClientHttpRequestFactory`, `java.net.http.HttpClient`) | İsteği iptal eder, bayrağı geri koyar, `ResourceAccessException: Request was interrupted` | **Hemen** (< 1 sn) |
| `SIMPLE` (`SimpleClientHttpRequestFactory`, `HttpURLConnection`) | Duymaz, soket okumasında beklemeye devam eder | Ancak **read timeout** dolunca |

Bu yüzden iki savunma birlikte gerekir: istemcide **read timeout** (her durumda son sınır, `readTimeoutAloneProtectsTheCallerEvenWithoutAnExecutor`) ve interrupt'ı duyan bir istemci (havuzu çabuk boşaltmak için).

## MDC

Log'daki `requestId` bir `ThreadLocal`'da (MDC) duruyor ve başka thread'e kendiliğinden geçmez. `PriceTask` çağıranın MDC'sini kopyalar, worker'da kurar, iş bitince worker'ın eski MDC'sini geri koyar. Yoksa bir sonraki görev önceki isteğin `requestId`'siyle log yazardı (`propagatesCallerMdcAndCleansWorkerAfterwards`). `@Async` tarafında aynı işi [`MdcTaskDecorator`](../app/src/main/java/io/paramix/threadlab/async/MdcTaskDecorator.java) yapıyor: Boot, tek bir `TaskDecorator` bean'ini kendi executor'ına otomatik takar (`AsyncMdcTest`).

## Kendi havuzundan kendine görev vermek

Bir görev aynı havuza alt görev verip sonucunu beklerse ve bütün worker'lar böyle bekliyorsa, alt görevleri çalıştıracak kimse kalmaz: kilitlenme. Sınıf, çağıran kendi worker'ıysa işi yerinde çalıştırıyor (`nestedSubmissionFromOwnWorkerDoesNotDeadlock`).

## Metrikler (`MeterRegistry`)

`MeterRegistry` Micrometer'ın metrik deposu. Actuator `/actuator/prometheus` ile dışarı açar. Sınıf `ObjectProvider<MeterRegistry>` alıyor: registry yoksa (ör. birim testinde) metrik bağlamadan çalışır.

| Metrik | Ne söyler? |
|---|---|
| `executor_active_threads{name="historical-price"}` | Şu an kaç worker iş yapıyor |
| `executor_queued_tasks` | Kuyrukta bekleyen. Sürekli büyüyorsa havuz yetişmiyor |
| `executor_pool_size_threads` | Havuzdaki thread sayısı (boşta 0'a iner) |
| `executor_completed_tasks_total` | Biten iş sayısı |
| `executor_caller_runs_total` | Doyma yüzünden çağıranda çalışan iş. 0'dan büyükse alarm kur |

## Kapanış: `destroy()`

```
shutdown()                          → yeni görev alma, kuyruktakiler dahil hepsini bitir
awaitTermination(shutdownTimeout)   → en fazla 10 sn bekle
  süre dolduysa: shutdownNow()      → çalışanları interrupt et, kuyruktakileri iptal et (future'ları biter)
  awaitTermination(1 sn)            → interrupt'a tepki vermeyen kaldıysa logla
```

`destroy()`, Spring'in bean'leri yok ettiği en son adımda çağrılır. HTTP istekleri o noktada çoktan bitmiştir ([03](03-spring-boot-kapanis.md)). Süre dolarsa kalan iş bekleyen kimse olmadığı için yarıda kesilir.
