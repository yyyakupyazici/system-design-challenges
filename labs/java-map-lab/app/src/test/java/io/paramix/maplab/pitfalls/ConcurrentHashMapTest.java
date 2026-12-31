package io.paramix.maplab.pitfalls;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ConcurrentHashMapTest {

    @Test
    @DisplayName("Null anahtar ve değer yasak, sorgu da dahil")
    void nullsAreForbidden() {
        ConcurrentHashMap<String, String> m = new ConcurrentHashMap<>();

        assertThatThrownBy(() -> m.put("k", null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> m.put(null, "v")).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> m.containsKey(null)).isInstanceOf(NullPointerException.class);
        // Neden? get() null dönerse "yok" mu "null değer" mi ayırt edilemez, ve
        // concurrent ortamda containsKey ile sonradan kontrol etmek yarışa açık.
    }

    @Test
    @DisplayName("Check-then-act thread-safe DEĞİL: iki thread aynı değeri okuyup bir güncellemeyi kaybeder")
    void checkThenActLosesUpdates() throws Exception {
        ConcurrentHashMap<String, Integer> counter = new ConcurrentHashMap<>(Map.of("hits", 0));
        CountDownLatch bothRead = new CountDownLatch(2);

        Runnable naiveIncrement = () -> {
            int current = counter.get("hits");
            bothRead.countDown();
            await(bothRead); // iki thread de okumadan kimse yazmasın: yarışı garantiye alıyoruz
            counter.put("hits", current + 1);
        };
        runConcurrently(naiveIncrement, naiveIncrement);

        assertThat(counter.get("hits")).isEqualTo(1); // 2 olmalıydı
    }

    @Test
    @DisplayName("merge atomik: 8 thread × 10.000 artış kaybolmaz")
    void mergeIsAtomic() throws Exception {
        ConcurrentHashMap<String, Long> counter = new ConcurrentHashMap<>();
        Runnable increments = () -> {
            for (int i = 0; i < 10_000; i++) {
                counter.merge("hits", 1L, Long::sum);
            }
        };

        runConcurrently(increments, increments, increments, increments, increments, increments, increments, increments);

        assertThat(counter.get("hits")).isEqualTo(80_000L);
    }

    @Test
    @DisplayName("computeIfAbsent atomik: aynı anahtar için fonksiyon bir kez çalışır")
    void computeIfAbsentRunsOnce() throws Exception {
        ConcurrentHashMap<String, Object> m = new ConcurrentHashMap<>();
        AtomicInteger calls = new AtomicInteger();
        CountDownLatch start = new CountDownLatch(1);
        Runnable task = () -> {
            await(start);
            m.computeIfAbsent("conn", k -> {
                calls.incrementAndGet();
                return new Object();
            });
        };

        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            Future<?>[] futures = new Future<?>[8];
            for (int i = 0; i < 8; i++) {
                futures[i] = pool.submit(task);
            }
            start.countDown();
            for (Future<?> f : futures) {
                f.get(5, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }

        assertThat(calls).hasValue(1);
    }

    @Test
    @DisplayName("computeIfAbsent içinde aynı bin'e recursive yazma: IllegalStateException 'Recursive update'")
    void recursiveComputeIfAbsentInSameBinThrows() {
        ConcurrentHashMap<String, Integer> m = new ConcurrentHashMap<>();
        // "Aa" ve "BB" aynı hashCode'a sahip (2112): aynı bin'e düşerler.
        assertThat("Aa".hashCode()).isEqualTo("BB".hashCode());

        assertThatThrownBy(() -> m.computeIfAbsent("Aa", k -> m.computeIfAbsent("BB", k2 -> 1) + 1))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Recursive update");
    }

    @Test
    @DisplayName("computeIfAbsent bin'i kilitler: yavaş yükleme aynı bin'deki başka anahtarı bekletir")
    void slowComputeBlocksOtherKeysInSameBin() throws Exception {
        ConcurrentHashMap<String, Integer> m = new ConcurrentHashMap<>();
        CountDownLatch insideCompute = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);

        Thread slow = Thread.ofPlatform().start(() -> m.computeIfAbsent("Aa", k -> {
            insideCompute.countDown();
            await(release); // "DB çağrısı"
            return 1;
        }));
        insideCompute.await();

        Thread other = Thread.ofPlatform().start(() -> m.put("BB", 2)); // başka anahtar, aynı bin
        other.join(300);

        assertThat(other.isAlive()).as("BB'ye yazan thread, Aa'nın yüklemesini bekliyor").isTrue();
        assertThat(m.get("BB")).as("get kilitsizdir, beklemez").isNull();

        release.countDown();
        slow.join();
        other.join();
        assertThat(m).containsEntry("Aa", 1).containsEntry("BB", 2);
    }

    @Test
    @DisplayName("newKeySet: thread-safe Set, KeySetView(default) ile 'ekle = varsayılan değerle put'")
    void keySetViews() {
        Set<String> seen = ConcurrentHashMap.newKeySet();
        ConcurrentHashMap<String, Boolean> flags = new ConcurrentHashMap<>();
        Set<String> enabled = flags.keySet(Boolean.TRUE);

        assertThat(seen.add("a")).isTrue();
        assertThat(seen.add("a")).isFalse();
        enabled.add("feature-x");
        assertThat(flags).containsEntry("feature-x", true);
    }

    @Test
    @DisplayName("Bulk işlemler: search, reduce, forEach paralellik eşiğiyle")
    void bulkOperations() {
        ConcurrentHashMap<String, Long> balances = new ConcurrentHashMap<>();
        for (long i = 1; i <= 10_000; i++) {
            balances.put("acc-" + i, i);
        }

        long total = balances.reduceValuesToLong(1_000, Long::longValue, 0L, Long::sum);
        String rich = balances.search(1_000, (k, v) -> v == 10_000 ? k : null);
        long count = balances.mappingCount(); // int taşmasın diye long

        assertThat(total).isEqualTo(10_000L * 10_001 / 2);
        assertThat(rich).isEqualTo("acc-10000");
        assertThat(count).isEqualTo(10_000L);
    }

    private static void runConcurrently(Runnable... tasks) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(tasks.length);
        try {
            Future<?>[] futures = new Future<?>[tasks.length];
            for (int i = 0; i < tasks.length; i++) {
                futures[i] = pool.submit(tasks[i]);
            }
            for (Future<?> f : futures) {
                f.get(30, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(5, TimeUnit.SECONDS)) {
                throw new IllegalStateException("latch timed out");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
