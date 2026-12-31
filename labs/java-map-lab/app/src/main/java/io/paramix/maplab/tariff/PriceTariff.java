package io.paramix.maplab.tariff;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Collections;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;

/**
 * "Şu tarihten itibaren fiyat X" tarifesi. Bir andaki fiyat, o andan önceki ya da o andaki
 * son değişikliktir: {@code floorEntry}.
 *
 * <p>Okuyucular çok, yazarlar az: copy-on-write. Her değişiklik yeni bir {@link TreeMap} kurup
 * volatile alana yazar; okuyucular kilitsiz, her zaman tutarlı bir sürüm görür.
 * Dışarıya verilen map {@link Collections#unmodifiableNavigableMap} ile sarılır. Bu burada güvenli
 * çünkü alttaki map bir daha hiç değişmiyor; değişseydi "unmodifiable" view değişikliği gösterirdi.
 */
public final class PriceTariff {

    private volatile NavigableMap<Instant, BigDecimal> changes = Collections.emptyNavigableMap();

    public synchronized void schedule(Instant effectiveFrom, BigDecimal price) {
        Objects.requireNonNull(effectiveFrom, "effectiveFrom");
        if (price == null || price.signum() < 0) {
            throw new IllegalArgumentException("price must be >= 0: " + price);
        }
        TreeMap<Instant, BigDecimal> next = new TreeMap<>(changes);
        next.put(effectiveFrom, price);
        changes = Collections.unmodifiableNavigableMap(next);
    }

    /** Henüz yürürlüğe girmemiş değişiklikleri iptal eder. {@code tailMap(..).clear()} asıl map'ten siler. */
    public synchronized int cancelFrom(Instant from) {
        TreeMap<Instant, BigDecimal> next = new TreeMap<>(changes);
        NavigableMap<Instant, BigDecimal> future = next.tailMap(from, true);
        int removed = future.size();
        future.clear();
        changes = Collections.unmodifiableNavigableMap(next);
        return removed;
    }

    public Optional<BigDecimal> priceAt(Instant at) {
        Map.Entry<Instant, BigDecimal> entry = changes.floorEntry(at);
        return entry == null ? Optional.empty() : Optional.of(entry.getValue());
    }

    /** Bir sonraki fiyat değişikliği (kesin olarak {@code after}'dan sonra). */
    public Optional<Map.Entry<Instant, BigDecimal>> nextChangeAfter(Instant after) {
        return Optional.ofNullable(changes.higherEntry(after));
    }

    /**
     * {@code [from, to)} aralığına dokunan fiyatlar: aralığın başında geçerli olan fiyat ve
     * aralık içindeki değişiklikler. Fatura hesaplamanın ilk adımı.
     */
    public NavigableMap<Instant, BigDecimal> pricesBetween(Instant from, Instant to) {
        if (!from.isBefore(to)) {
            throw new IllegalArgumentException("from must be before to");
        }
        NavigableMap<Instant, BigDecimal> snapshot = changes; // tek okuma: iki satır aynı sürümü görsün
        TreeMap<Instant, BigDecimal> result = new TreeMap<>(snapshot.subMap(from, true, to, false));
        Map.Entry<Instant, BigDecimal> atStart = snapshot.floorEntry(from);
        if (atStart != null) {
            result.put(from, atStart.getValue());
        }
        return Collections.unmodifiableNavigableMap(result);
    }

    public NavigableMap<Instant, BigDecimal> all() {
        return changes;
    }
}
