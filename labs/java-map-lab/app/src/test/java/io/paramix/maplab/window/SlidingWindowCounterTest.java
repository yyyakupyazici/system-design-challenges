package io.paramix.maplab.window;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class SlidingWindowCounterTest {

    /** Testin elle ilerlettiği saat. */
    static final class ManualClock extends Clock {
        private Instant now = Instant.parse("2026-12-23T10:00:00Z");

        void advance(Duration d) {
            now = now.plus(d);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    @Test
    @DisplayName("Pencere kayar: eski saniyeler sayımdan düşer ve map'ten silinir")
    void windowSlides() {
        ManualClock clock = new ManualClock();
        SlidingWindowCounter counter = new SlidingWindowCounter(Duration.ofSeconds(10), clock);

        counter.record(5);               // t=0
        clock.advance(Duration.ofSeconds(4));
        counter.record(3);               // t=4
        clock.advance(Duration.ofSeconds(5));
        assertThat(counter.count()).isEqualTo(8);   // t=9: ikisi de pencerede

        clock.advance(Duration.ofSeconds(1));
        assertThat(counter.count()).isEqualTo(3);   // t=10: t=0 düştü
        assertThat(counter.bucketCount()).isEqualTo(1); // headMap(..).clear() gerçekten sildi

        clock.advance(Duration.ofSeconds(10));
        assertThat(counter.count()).isZero();
        assertThat(counter.bucketCount()).isZero();
    }

    @Test
    @DisplayName("tryAcquire: limit dolunca reddeder, pencere kayınca yeniden izin verir")
    void rateLimits() {
        ManualClock clock = new ManualClock();
        SlidingWindowCounter limiter = new SlidingWindowCounter(Duration.ofSeconds(60), clock);

        for (int i = 0; i < 3; i++) {
            assertThat(limiter.tryAcquire(3)).isTrue();
            clock.advance(Duration.ofSeconds(1));
        }
        assertThat(limiter.tryAcquire(3)).isFalse();

        // Kayıtlar t=0, 1, 2'de. Şimdi t=3. t=60'ta pencere [1, 60]: sadece t=0 düştü, bir yer açıldı.
        clock.advance(Duration.ofSeconds(57));
        assertThat(limiter.tryAcquire(3)).isTrue();
        assertThat(limiter.tryAcquire(3)).isFalse();
    }

    @Test
    @DisplayName("Aynı saniyedeki kayıtlar tek kovada toplanır")
    void sameSecondSharesBucket() {
        ManualClock clock = new ManualClock();
        SlidingWindowCounter counter = new SlidingWindowCounter(Duration.ofSeconds(5), clock);

        for (int i = 0; i < 100; i++) {
            counter.record();
        }

        assertThat(counter.bucketCount()).isEqualTo(1);
        assertThat(counter.count()).isEqualTo(100);
    }
}
