package io.paramix.maplab.stock;

import java.util.Map;
import java.util.Objects;
import java.util.OptionalInt;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Flash sale stoğu. Bütün değişiklikler tek anahtar üzerinde atomik:
 * {@code merge}, {@code compute}, {@code computeIfPresent}, iki/üç argümanlı {@code remove}/{@code replace}.
 *
 * <p>Yasak olan desen, "check-then-act":
 * <pre>
 *   int available = stock.get(sku);       // iki thread de 1 okur
 *   if (available >= 1) stock.put(sku, available - 1); // ikisi de satar, stok 0, satış 2
 * </pre>
 * {@code ConcurrentHashMap} her çağrıyı tek tek thread-safe yapar, çağrıların toplamını yapmaz.
 */
public final class StockLedger {

    public enum Reservation { RESERVED, INSUFFICIENT, UNKNOWN_SKU }

    private final ConcurrentHashMap<String, Integer> stock = new ConcurrentHashMap<>();

    public void restock(String sku, int quantity) {
        requirePositive(quantity);
        stock.merge(Objects.requireNonNull(sku, "sku"), quantity, Math::addExact);
    }

    public Reservation reserve(String sku, int quantity) {
        requirePositive(quantity);
        // Lambda dışarıya sonuç döndüremez; tek elemanlı dizi, compute'un kilidi altında yazılıp okunur.
        Reservation[] result = {Reservation.UNKNOWN_SKU};
        stock.computeIfPresent(sku, (k, available) -> {
            if (available < quantity) {
                result[0] = Reservation.INSUFFICIENT;
                return available;
            }
            result[0] = Reservation.RESERVED;
            return available - quantity; // 0'da entry kalır: "tükendi" ile "böyle ürün yok" ayrı şeyler
        });
        return result[0];
    }

    public void release(String sku, int quantity) {
        requirePositive(quantity);
        // computeIfPresent: ürün bu arada kaldırıldıysa iade onu geri yaratmasın.
        stock.computeIfPresent(sku, (k, available) -> Math.addExact(available, quantity));
    }

    /** Fiyat/sayım düzeltmesi: sadece biz okuduktan sonra kimse değiştirmediyse yaz (CAS). */
    public boolean correct(String sku, int expected, int actual) {
        return stock.replace(sku, expected, actual);
    }

    /** Sadece stok sıfırsa ürünü kaldır. İki argümanlı remove, değer eşleşmezse dokunmaz. */
    public boolean discontinueIfSoldOut(String sku) {
        return stock.remove(sku, 0);
    }

    public OptionalInt available(String sku) {
        Integer value = stock.get(sku);
        return value == null ? OptionalInt.empty() : OptionalInt.of(value);
    }

    public long totalUnits() {
        // reduceValuesToLong: paralellik eşiği 1000'in üstünde ForkJoinPool kullanır.
        return stock.reduceValuesToLong(1_000, Integer::longValue, 0L, Long::sum);
    }

    public Map<String, Integer> snapshot() {
        return new TreeMap<>(stock);
    }

    private static void requirePositive(int quantity) {
        if (quantity <= 0) {
            throw new IllegalArgumentException("quantity must be positive: " + quantity);
        }
    }
}
