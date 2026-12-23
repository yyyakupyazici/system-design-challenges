package io.paramix.maplab.stock;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.paramix.maplab.stock.StockLedger.Reservation;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class StockLedgerTest {

    @Test
    @DisplayName("Rezervasyon sonuçları: yeterli, yetersiz, bilinmeyen ürün")
    void reservationOutcomes() {
        StockLedger ledger = new StockLedger();
        ledger.restock("tshirt", 2);

        assertThat(ledger.reserve("tshirt", 3)).isEqualTo(Reservation.INSUFFICIENT);
        assertThat(ledger.reserve("tshirt", 2)).isEqualTo(Reservation.RESERVED);
        assertThat(ledger.reserve("tshirt", 1)).isEqualTo(Reservation.INSUFFICIENT);
        assertThat(ledger.reserve("yok", 1)).isEqualTo(Reservation.UNKNOWN_SKU);
        assertThat(ledger.available("tshirt")).hasValue(0); // tükendi ama ürün duruyor
    }

    @Test
    @DisplayName("Flash sale: 1.000 alıcı, 100 stok → tam olarak 100 satış")
    void flashSaleNeverOversells() throws Exception {
        StockLedger ledger = new StockLedger();
        ledger.restock("ps6", 100);
        AtomicInteger sold = new AtomicInteger();
        CountDownLatch start = new CountDownLatch(1);

        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            Future<?>[] buyers = new Future<?>[1_000];
            for (int i = 0; i < buyers.length; i++) {
                buyers[i] = pool.submit(() -> {
                    start.await();
                    if (ledger.reserve("ps6", 1) == Reservation.RESERVED) {
                        sold.incrementAndGet();
                    }
                    return null;
                });
            }
            start.countDown();
            for (Future<?> f : buyers) {
                f.get(10, TimeUnit.SECONDS);
            }
        }

        assertThat(sold).hasValue(100);
        assertThat(ledger.available("ps6")).hasValue(0);
    }

    @Test
    @DisplayName("restock merge ile toplar, taşmada hata verir")
    void restockMergesAndDetectsOverflow() {
        StockLedger ledger = new StockLedger();
        ledger.restock("a", 5);
        ledger.restock("a", 7);

        assertThat(ledger.available("a")).hasValue(12);
        assertThatThrownBy(() -> ledger.restock("a", Integer.MAX_VALUE)).isInstanceOf(ArithmeticException.class);
        assertThat(ledger.available("a")).hasValue(12); // hata durumunda değer değişmedi
    }

    @Test
    @DisplayName("release kaldırılmış ürünü geri yaratmaz")
    void releaseDoesNotResurrect() {
        StockLedger ledger = new StockLedger();
        ledger.restock("a", 1);
        ledger.reserve("a", 1);
        assertThat(ledger.discontinueIfSoldOut("a")).isTrue();

        ledger.release("a", 1); // geç gelen iade

        assertThat(ledger.available("a")).isEmpty();
    }

    @Test
    @DisplayName("correct: CAS, değer arada değiştiyse yazmaz. discontinue: sadece stok 0 ise")
    void conditionalUpdates() {
        StockLedger ledger = new StockLedger();
        ledger.restock("a", 10);

        assertThat(ledger.correct("a", 9, 8)).isFalse();
        assertThat(ledger.correct("a", 10, 8)).isTrue();
        assertThat(ledger.discontinueIfSoldOut("a")).isFalse();
        assertThat(ledger.snapshot()).isEqualTo(Map.of("a", 8));
    }

    @Test
    @DisplayName("totalUnits: reduceValuesToLong")
    void totalUnits() {
        StockLedger ledger = new StockLedger();
        for (int i = 1; i <= 2_000; i++) {
            ledger.restock("sku-" + i, i);
        }

        assertThat(ledger.totalUnits()).isEqualTo(2_000L * 2_001 / 2);
    }
}
