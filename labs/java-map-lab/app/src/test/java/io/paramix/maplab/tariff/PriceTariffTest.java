package io.paramix.maplab.tariff;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class PriceTariffTest {

    private static final Instant JAN = Instant.parse("2026-01-01T00:00:00Z");
    private static final Instant MAR = Instant.parse("2026-03-01T00:00:00Z");
    private static final Instant JUL = Instant.parse("2026-07-01T00:00:00Z");

    private PriceTariff tariff;

    @BeforeEach
    void setUp() {
        tariff = new PriceTariff();
        tariff.schedule(JAN, new BigDecimal("100"));
        tariff.schedule(MAR, new BigDecimal("120"));
        tariff.schedule(JUL, new BigDecimal("150"));
    }

    @Test
    @DisplayName("priceAt: o andaki ya da önceki son değişiklik (floorEntry)")
    void priceAtUsesFloor() {
        assertThat(tariff.priceAt(Instant.parse("2025-12-31T23:59:59Z"))).isEmpty();
        assertThat(tariff.priceAt(JAN)).contains(new BigDecimal("100"));
        assertThat(tariff.priceAt(Instant.parse("2026-02-28T12:00:00Z"))).contains(new BigDecimal("100"));
        assertThat(tariff.priceAt(MAR)).contains(new BigDecimal("120"));
        assertThat(tariff.priceAt(Instant.parse("2030-01-01T00:00:00Z"))).contains(new BigDecimal("150"));
    }

    @Test
    @DisplayName("nextChangeAfter: kesin olarak sonraki değişiklik (higherEntry)")
    void nextChange() {
        assertThat(tariff.nextChangeAfter(MAR)).contains(Map.entry(JUL, new BigDecimal("150")));
        assertThat(tariff.nextChangeAfter(JUL)).isEmpty();
    }

    @Test
    @DisplayName("pricesBetween: aralığın başında geçerli fiyat + aralıktaki değişiklikler")
    void pricesBetween() {
        Instant feb = Instant.parse("2026-02-01T00:00:00Z");
        Instant aug = Instant.parse("2026-08-01T00:00:00Z");

        var prices = tariff.pricesBetween(feb, aug);

        assertThat(prices).containsExactly(
                Map.entry(feb, new BigDecimal("100")),
                Map.entry(MAR, new BigDecimal("120")),
                Map.entry(JUL, new BigDecimal("150")));
        assertThat(tariff.pricesBetween(feb, MAR)).containsOnlyKeys(feb); // to hariç
    }

    @Test
    @DisplayName("cancelFrom: tailMap(..).clear() ile gelecek değişiklikleri iptal")
    void cancelFuture() {
        assertThat(tariff.cancelFrom(MAR)).isEqualTo(2);

        assertThat(tariff.all()).containsOnlyKeys(JAN);
        assertThat(tariff.priceAt(JUL)).contains(new BigDecimal("100"));
    }

    @Test
    @DisplayName("Okuyucuya verilen sürüm değişmez ve sonraki yazmalardan etkilenmez")
    void readersSeeImmutableSnapshots() {
        var before = tariff.all();

        tariff.schedule(Instant.parse("2026-12-01T00:00:00Z"), BigDecimal.ONE);

        assertThat(before).hasSize(3);
        assertThat(tariff.all()).hasSize(4);
        assertThatThrownBy(() -> before.put(JAN, BigDecimal.ZERO)).isInstanceOf(UnsupportedOperationException.class);
    }
}
