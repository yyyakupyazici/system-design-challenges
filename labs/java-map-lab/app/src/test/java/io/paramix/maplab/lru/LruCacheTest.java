package io.paramix.maplab.lru;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class LruCacheTest {

    @Test
    @DisplayName("Kapasite aşılınca en uzun süre erişilmeyen atılır, get erişim sayılır")
    void evictsLeastRecentlyUsed() {
        LruCache<String, Integer> cache = new LruCache<>(3);
        cache.put("a", 1);
        cache.put("b", 2);
        cache.put("c", 3);

        cache.get("a");   // a artık en yeni
        cache.put("d", 4); // en eski b, o gider

        assertThat(cache.snapshot().sequencedKeySet()).containsExactly("c", "a", "d");
        assertThat(cache.get("b")).isEmpty();
        assertThat(cache.stats().evictions()).isEqualTo(1);
    }

    @Test
    @DisplayName("İsabet oranı sayılır")
    void tracksHitRatio() {
        LruCache<String, Integer> cache = new LruCache<>(2);
        cache.put("a", 1);

        cache.get("a");
        cache.get("a");
        cache.get("x");

        assertThat(cache.stats().hits()).isEqualTo(2);
        assertThat(cache.stats().misses()).isEqualTo(1);
        assertThat(cache.stats().hitRatio()).isCloseTo(0.666, org.assertj.core.data.Offset.offset(0.01));
    }

    @Test
    @DisplayName("Snapshot kopyadır: üzerinde değişiklik cache'i etkilemez")
    void snapshotIsACopy() {
        LruCache<String, Integer> cache = new LruCache<>(2);
        cache.put("a", 1);

        cache.snapshot().clear();

        assertThat(cache.get("a")).contains(1);
    }

    @Test
    @DisplayName("Yavaş yükleme kilidin dışında: başka anahtarların okunmasını bekletmez")
    void slowLoadDoesNotBlockOtherKeys() throws Exception {
        LruCache<String, Integer> cache = new LruCache<>(10);
        cache.put("hot", 1);
        CountDownLatch loading = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);

        Thread loader = Thread.ofPlatform().start(() -> cache.getOrLoad("cold", k -> {
            loading.countDown();
            try {
                release.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return 2;
        }));
        loading.await();

        long start = System.nanoTime();
        assertThat(cache.get("hot")).contains(1);
        assertThat(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start)).isLessThan(200);

        release.countDown();
        loader.join();
        assertThat(cache.get("cold")).contains(2);
    }

    @Test
    @DisplayName("Eşzamanlı getOrLoad: herkes aynı değeri görür, cache boyu kapasiteyi aşmaz")
    void concurrentAccessKeepsInvariants() throws Exception {
        LruCache<Integer, String> cache = new LruCache<>(50);
        AtomicInteger loads = new AtomicInteger();
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            Future<?>[] futures = new Future<?>[8];
            for (int t = 0; t < 8; t++) {
                futures[t] = pool.submit(() -> {
                    for (int i = 0; i < 20_000; i++) {
                        int key = i % 100;
                        String value = cache.getOrLoad(key, k -> {
                            loads.incrementAndGet();
                            return "v" + k;
                        });
                        assertThat(value).isEqualTo("v" + key);
                    }
                });
            }
            for (Future<?> f : futures) {
                f.get(30, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }

        LruCache.Stats stats = cache.stats();
        assertThat(stats.size()).isEqualTo(50);
        assertThat(stats.hits() + stats.misses()).isEqualTo(8 * 20_000);
        assertThat(loads.get()).isEqualTo((int) stats.misses());
    }
}
