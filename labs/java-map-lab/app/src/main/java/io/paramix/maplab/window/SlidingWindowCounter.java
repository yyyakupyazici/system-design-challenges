package io.paramix.maplab.window;

import java.time.Clock;
import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.ConcurrentNavigableMap;
import java.util.concurrent.ConcurrentSkipListMap;
import java.util.concurrent.atomic.LongAdder;

/**
 * Saniye kovalı kayan pencere sayacı (rate limiting, "son 1 dakikada kaç hata?").
 *
 * <p>Kovalar zamana göre sıralı bir {@link ConcurrentSkipListMap}'te. Eski kovaları silmek tek satır:
 * {@code buckets.headMap(cutoff).clear()}. {@code headMap} bir kopya değil, canlı view; ona yapılan
 * {@code clear()} asıl map'ten siler. Pencere toplamı da {@code tailMap(cutoff)} view'ı üzerinden.
 */
public final class SlidingWindowCounter {

    private final long windowSeconds;
    private final Clock clock;
    private final ConcurrentSkipListMap<Long, LongAdder> buckets = new ConcurrentSkipListMap<>();

    public SlidingWindowCounter(Duration window, Clock clock) {
        if (window.toSeconds() <= 0) {
            throw new IllegalArgumentException("window must be at least one second");
        }
        this.windowSeconds = window.toSeconds();
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public void record() {
        record(1);
    }

    public void record(long amount) {
        long now = nowSecond();
        buckets.computeIfAbsent(now, k -> new LongAdder()).add(amount);
        evictOlderThan(now);
    }

    public long count() {
        long now = nowSecond();
        evictOlderThan(now);
        long total = 0;
        for (LongAdder adder : window(now).values()) {
            total += adder.sum();
        }
        return total;
    }

    /** Limit dolmadıysa kaydeder. Yaklaşık: kontrol ile kayıt arasında başka thread'ler de geçebilir. */
    public boolean tryAcquire(long limit) {
        if (count() >= limit) {
            return false;
        }
        record();
        return true;
    }

    public int bucketCount() {
        return buckets.size();
    }

    private ConcurrentNavigableMap<Long, LongAdder> window(long now) {
        return buckets.tailMap(now - windowSeconds + 1, true);
    }

    private void evictOlderThan(long now) {
        buckets.headMap(now - windowSeconds + 1).clear();
    }

    private long nowSecond() {
        return clock.millis() / 1_000;
    }
}
