package io.paramix.maplab.memo;

import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.BiFunction;
import java.util.function.Function;

/**
 * Recursive fonksiyonları da destekleyen, thread-safe memoization.
 *
 * <p>Neden {@code map.computeIfAbsent(key, fn)} değil?
 * <ul>
 *   <li>{@code HashMap}: fonksiyon map'i değiştirirse (recursive çağrı) Java 9+ {@code ConcurrentModificationException}.</li>
 *   <li>{@code ConcurrentHashMap}: fonksiyon bin kilidi altında çalışır. Aynı bin'e düşen recursive çağrı
 *       {@code IllegalStateException: Recursive update} verir; yavaş bir hesap aynı bin'deki
 *       başka anahtarları da bekletir.</li>
 * </ul>
 *
 * <p>Burada map'e hesaplanmış değer değil, bir {@link CompletableFuture} konur. Yer {@code putIfAbsent}
 * ile atomik olarak ayrılır, hesap kilidin <b>dışında</b> yapılır. Aynı anahtarı isteyen diğer
 * thread'ler aynı future'ı bekler, hesap bir kez yapılır. Hata olursa future map'ten çıkarılır,
 * bir sonraki çağrı yeniden dener (hatayı cache'lemek istemeyiz).
 */
public final class Memoizer<K, V> implements Function<K, V> {

    private final ConcurrentHashMap<K, CompletableFuture<V>> cache = new ConcurrentHashMap<>();
    private final BiFunction<Function<K, V>, K, V> body;
    private final LongAdder computations = new LongAdder();
    /** Bu thread'in şu an hesapladığı anahtarlar: kendini bekleyen döngüyü deadlock yerine hatayla yakalar. */
    private final ThreadLocal<Set<K>> inProgress = ThreadLocal.withInitial(HashSet::new);

    private Memoizer(BiFunction<Function<K, V>, K, V> body) {
        this.body = body;
    }

    public static <K, V> Memoizer<K, V> of(Function<K, V> fn) {
        Objects.requireNonNull(fn, "fn");
        return new Memoizer<>((self, key) -> fn.apply(key));
    }

    /** {@code self} ile kendini çağırabilen fonksiyon: {@code (self, n) -> self.apply(n - 1) + ...} */
    public static <K, V> Memoizer<K, V> recursive(BiFunction<Function<K, V>, K, V> body) {
        return new Memoizer<>(Objects.requireNonNull(body, "body"));
    }

    @Override
    public V apply(K key) {
        CompletableFuture<V> future = cache.get(key);
        if (future == null) {
            CompletableFuture<V> mine = new CompletableFuture<>();
            future = cache.putIfAbsent(key, mine);
            if (future == null) {
                return compute(key, mine);
            }
        }
        if (!future.isDone() && inProgress.get().contains(key)) {
            throw new IllegalStateException("cyclic dependency on key " + key);
        }
        try {
            return future.join();
        } catch (CompletionException e) {
            throw e.getCause() instanceof RuntimeException re ? re : e;
        }
    }

    private V compute(K key, CompletableFuture<V> mine) {
        Set<K> active = inProgress.get();
        active.add(key);
        try {
            computations.increment();
            V value = body.apply(this, key);
            mine.complete(value);
            return value;
        } catch (RuntimeException | Error e) {
            cache.remove(key, mine); // iki argümanlı remove: sadece hâlâ bizim future'ımızsa sil
            mine.completeExceptionally(e);
            throw e;
        } finally {
            active.remove(key);
            if (active.isEmpty()) {
                inProgress.remove(); // thread havuzlarında ThreadLocal sızmasın
            }
        }
    }

    public long computations() {
        return computations.sum();
    }

    public int size() {
        return cache.size();
    }
}
