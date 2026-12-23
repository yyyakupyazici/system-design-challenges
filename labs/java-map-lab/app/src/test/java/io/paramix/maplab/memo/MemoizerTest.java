package io.paramix.maplab.memo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigInteger;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class MemoizerTest {

    @Test
    @DisplayName("Recursive fibonacci: computeIfAbsent'ın patladığı yerde çalışır, her n bir kez hesaplanır")
    void recursiveFibonacci() {
        Memoizer<Integer, BigInteger> fib = Memoizer.recursive((self, n) ->
                n < 2 ? BigInteger.valueOf(n) : self.apply(n - 1).add(self.apply(n - 2)));

        assertThat(fib.apply(90)).isEqualTo(new BigInteger("2880067194370816120"));
        assertThat(fib.computations()).isEqualTo(91);
        assertThat(fib.size()).isEqualTo(91);
    }

    @Test
    @DisplayName("Aynı anahtarı isteyen 16 thread: hesap bir kez yapılır, herkes aynı sonucu alır")
    void computesOncePerKeyUnderContention() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        CountDownLatch release = new CountDownLatch(1);
        Memoizer<String, String> slow = Memoizer.of(key -> {
            calls.incrementAndGet();
            try {
                release.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return key.toUpperCase();
        });

        ExecutorService pool = Executors.newFixedThreadPool(16);
        try {
            Future<?>[] futures = new Future<?>[16];
            for (int i = 0; i < 16; i++) {
                futures[i] = pool.submit(() -> slow.apply("rapor"));
            }
            Thread.sleep(100);
            release.countDown();
            for (Future<?> f : futures) {
                assertThat(f.get(5, TimeUnit.SECONDS)).isEqualTo("RAPOR");
            }
        } finally {
            pool.shutdownNow();
        }

        assertThat(calls).hasValue(1);
    }

    @Test
    @DisplayName("Hata cache'lenmez: bir sonraki çağrı yeniden dener")
    void failuresAreNotCached() {
        AtomicInteger attempts = new AtomicInteger();
        Memoizer<String, Integer> flaky = Memoizer.of(key -> {
            if (attempts.incrementAndGet() == 1) {
                throw new IllegalStateException("geçici hata");
            }
            return 42;
        });

        assertThatThrownBy(() -> flaky.apply("x")).isInstanceOf(IllegalStateException.class);
        assertThat(flaky.apply("x")).isEqualTo(42);
        assertThat(flaky.apply("x")).isEqualTo(42);
        assertThat(attempts).hasValue(2);
    }

    @Test
    @DisplayName("Kendini bekleyen döngü deadlock yerine hata verir")
    void cyclicDependencyIsDetected() {
        Memoizer<String, Integer> cyclic = Memoizer.recursive((self, key) -> switch (key) {
            case "a" -> self.apply("b") + 1;
            case "b" -> self.apply("a") + 1;
            default -> 0;
        });

        assertThatThrownBy(() -> cyclic.apply("a"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("cyclic dependency");
        assertThat(cyclic.size()).isZero(); // yarım kalan future'lar temizlendi
    }
}
