# 01 · Thread, interrupt, volatile, daemon

Bu belgedeki her davranış bir testle kanıtlı: [`InterruptBehaviorTest`](../app/src/test/java/io/paramix/threadlab/concurrency/InterruptBehaviorTest.java), [`InterruptHandlingTest`](../app/src/test/java/io/paramix/threadlab/concurrency/InterruptHandlingTest.java), [`DaemonThreadTest`](../app/src/test/java/io/paramix/threadlab/concurrency/DaemonThreadTest.java). JDK 21 ile çalıştırıldı.

## 1. Interrupt bir rica, bir emir değil

Java'da bir thread'i dışarıdan güvenle **durduramazsın** (`Thread.stop()` kilitleri yarım bırakıp nesneleri bozuk halde bıraktığı için kaldırıldı). Yapabileceğin tek şey ona "dursan iyi olur" demek: `t.interrupt()`.

Bunun iki parçası var:

1. Hedef thread'in **kendi** `interrupted` bayrağı `true` yapılır (`Thread` sınıfında `volatile boolean interrupted`).
2. Thread şu an bekleme durumundaysa (sleep, wait, park) JVM onu uyandırır.

Gerisi hedef thread'in elinde. Bayrağa hiç bakmayan bir CPU döngüsü interrupt'ı sonsuza kadar görmez. Bu yüzden interrupt'ı hep **alan thread'in gözünden** düşün: "bu thread şu an ne yapıyor, bu sinyali nerede fark eder?"

## 2. Hangi bekleme interrupt'a nasıl cevap verir?

| Thread şu an ne yapıyor? | Interrupt gelince | Bayrak | Test |
|---|---|---|---|
| `Thread.sleep` | Hemen `InterruptedException` | Temizlenir | `sleepWakesUpThrowsAndClearsTheFlag` |
| Bayrak önceden `true` iken `sleep` çağırır | 0 ms'de fırlatır, hiç uyumaz | Temizlenir | `sleepFailsImmediatelyWhenTheFlagIsAlreadySet` |
| `LockSupport.park` | Sessizce döner, istisna yok | **Kalır** | `parkReturnsSilentlyAndKeepsTheFlag` |
| `lock.lock()` | Beklemeye devam eder, kilidi alınca bayrağı geri koyar | Kalır | `lockKeepsWaitingButRestoresTheFlagOnceItGetsTheLock` |
| `lock.lockInterruptibly()` | `InterruptedException` | Temizlenir | `lockInterruptiblyGivesUpImmediately` |
| `Object.wait` | Önce monitörü geri almak zorunda, sonra fırlatır | Temizlenir | `waitMustReacquireTheMonitorBeforeThrowing` |
| `synchronized` bloğuna girmeyi bekler | **Hiçbir şey olmaz** | Kalır | `waitingToEnterSynchronizedIgnoresInterrupt` |
| Platform thread'de soket `read` | **Hiçbir şey olmaz**, ancak `SO_TIMEOUT` kurtarır | Kalır | `platformThreadSocketReadIgnoresInterruptUntilReadTimeout` |
| Virtual thread'de soket `read` | `SocketException: Closed by interrupt`, soket kapanır | Kalır | `virtualThreadSocketReadIsAbortedAndTheSocketClosed` |
| NIO `InterruptibleChannel` | `ClosedByInterruptException`, kanal kapanır | Kalır | `interruptClosesAnInterruptibleNioChannel` |

Çıkarılacak ders: **klasik bloklayan I/O interrupt'ı duymaz.** HTTP istemcisinin, JDBC sürücüsünün timeout'u bu yüzden şart. Interrupt sadece ek bir sinyaldir.

## 3. `Thread.sleep` neden `InterruptedException` atar?

`sleep` "bekliyorum" demek. Biri seni durdurmak isterse uykudan uyanman gerekir, ama `sleep`'in dönüş değeri yok. Uyandırıldığını sana söylemenin tek yolu bir istisna. Checked olması da bilinçli: derleyici seni "biri seni durdurmak isterse ne yapacaksın?" sorusunu cevaplamaya zorluyor.

İstisna fırlatılırken bayrak **temizlenir**, çünkü sinyal artık istisnanın içinde taşınıyor. Bu da şu kuralın sebebi:

## 4. `catch` içinde neden `Thread.currentThread().interrupt()`?

```java
try {
    Thread.sleep(500);
} catch (InterruptedException e) {
    Thread.currentThread().interrupt(); // sinyali geri koy
    return;                              // ve dur
}
```

İki doğru seçenek var: istisnayı yukarı fırlat, ya da yapamıyorsan (ör. `Runnable.run` checked istisna atamaz) bayrağı geri koy. Yutmak sinyali kaybettirir. Yukarıdaki kod, havuz ya da çağıran döngü "biri durmamı istedi" bilgisini artık hiç göremez.

[`InterruptHandlingTest`](../app/src/test/java/io/paramix/threadlab/concurrency/InterruptHandlingTest.java) bunu sayıyla gösteriyor: 2. turda interrupt edilen döngü, interrupt'ı yutan çağrıyla 6 turluk sınırın sonuna kadar döner, bayrağı geri koyan çağrıyla 2. turda durur. `catch (Exception e)` de `InterruptedException`'ı yakalar ve aynı şekilde yutar.

`Thread.interrupted()` bayrağı **okur ve temizler**, `isInterrupted()` sadece okur. "Kontrol edeyim" derken yanlışlıkla temizleme.

## 5. Kim tüketebilir?

Bir thread'in sahibi (onu yaratan, yani havuz) interrupt'ın son tüketicisi olabilir. `ThreadPoolExecutor` iki görev arasında bayrağı temizler (`threadPoolClearsTheFlagBeforeTheNextTask`). Aksi halde önceki görevin interrupt'ı sonraki masum görevi bozardı. Senin görevin, havuzun thread'ine ait bir sinyali yutmak değil, geri koymak.

## 6. `yield` ne işe yarar?

`Thread.yield()` zamanlayıcıya "başkası çalışmak istiyorsa önce o çalışsın" der. Garanti vermez, uygulama kodunda neredeyse hiç kullanılmaz. JDK içinde kısa bekleme döngülerinde görürsün. Örneğin `FutureTask.handlePossibleCancellationInterrupt`, iptal eden thread interrupt'ı göndermeyi bitirene kadar `yield` ile döner.

## 7. `CompletableFuture.cancel(true)` interrupt etmez

| | `cancel(true)` çalışan thread'i interrupt eder mi? |
|---|---|
| `FutureTask` (`executor.submit`) | Evet |
| `CompletableFuture` (`supplyAsync`, `orTimeout`) | **Hayır**: sadece sonucu "iptal" olarak işaretler, iş arka planda sürer |

Test: `completableFutureCancelDoesNotInterruptButFutureTaskCancelDoes`. Bu yüzden [`HistoricalPriceTaskExecutor`](../app/src/main/java/io/paramix/threadlab/pricing/HistoricalPriceTaskExecutor.java) ikisini birbirine bağlayan bir `PriceTask` kullanıyor ([02](02-executor-ve-havuz.md)).

## 8. Neden `volatile`?

Bayrak her thread'in kendi alanı ama onu **başka bir thread yazıyor** (interrupt eden), **sahibi okuyor**. İki farklı thread aynı alana dokunuyor. `volatile` olmadan JIT, okumayı döngünün dışına taşıyabilir ve thread değişikliği hiç görmez. `volatile` iki şey sağlar: görünürlük (yazılan, okuyanın bir sonraki okumasında görünür) ve sıralama (yazmadan önceki her şey de görünür). Atomiklik sağlamaz: `count++` gibi oku-değiştir-yaz işlemleri için `AtomicInteger` ya da kilit gerekir.

JLS 17.4.4 ayrıca bunu garanti eder: `t.interrupt()` çağrısı, `t`'nin interrupt'ı gördüğü noktadan (istisna, `isInterrupted()`) *önce olur* (happens-before).

## 9. Daemon

JVM, **daemon olmayan** son thread bittiğinde çıkar. Daemon thread'ler bunu engellemez, JVM çıkarken ortasından kesilirler: `finally` blokları çalışmaz.

| | Kanıt (`DaemonThreadTest`, ayrı bir JVM süreci) |
|---|---|
| Non-daemon thread main bitince de çalışır, `finally` çalışır | Çıktıda `finally ran` var |
| Daemon thread main bitince kesilir | Çıktıda `step 1` yok |

Bilinmesi gerekenler:

- Daemon durumu yaratan thread'den miras alınır. Virtual thread'ler her zaman daemon.
- `setDaemon` sadece thread **canlıyken** `IllegalThreadStateException` atar. Başlamadan önce de, bittikten sonra da sorun çıkarmaz. (Sohbette "başladıktan sonra atar" demiştim. Test, bitmiş thread'de atmadığını gösterdi.)
- SIGTERM, `System.exit` ve Spring'in kapanışı daemon bayrağına bakmaz: shutdown hook'lar biter, JVM durur, geriye kalan **bütün** thread'ler kesilir.

**Historical price havuzu için daemon mantıklı mı?** Evet, şu şartla: kapanışı daemon bayrağına değil `destroy()`'a bırakıyorsun. Spring context kapanırken `destroy()` havuzu düzgünce boşaltıyor. Daemon olmak sadece bir emniyet: Spring dışı bir hata yüzünden `destroy()` çağrılmazsa, havuz thread'leri JVM'in çıkmasını engellemez. Kaybedilen bir fiyat sorgusu yeniden sorulabilir. Yarım kalmaması gereken bir iş (ödeme, dosya yazma) olsaydı daemon kullanmaz, kapanışta bitmesini beklerdin.
