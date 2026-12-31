package io.paramix.maplab.lru;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.SequencedMap;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Function;

/**
 * {@link LinkedHashMap}'in access-order modu ve {@code removeEldestEntry} kancasıyla kurulmuş LRU cache.
 *
 * <p>İki tuzak kapatılıyor:
 * <ul>
 *   <li>Access-order modunda {@code get()} bile listeyi değiştirir (yapısal değişiklik). Okuma da
 *       yazma gibi kilit ister, {@code ReadWriteLock}'un read kilidi burada <b>yanlış</b> olur.</li>
 *   <li>{@code computeIfAbsent} kilit altında yüklemeyi çağırır. Yükleme yavaşsa bütün cache
 *       bekler. {@link #getOrLoad} bu yüzden yüklemeyi kilidin dışında yapar.</li>
 * </ul>
 */
public final class LruCache<K, V> {

    private final int capacity;
    private final ReentrantLock lock = new ReentrantLock();
    private final LinkedHashMap<K, V> map;

    private long hits;
    private long misses;
    private long evictions;

    public LruCache(int capacity) {
        if (capacity <= 0) {
            throw new IllegalArgumentException("capacity must be positive: " + capacity);
        }
        this.capacity = capacity;
        // HashMap.newHashMap gibi: kapasiteyi eleman sayısından hesapla, ilk dolumda resize olmasın.
        int initialCapacity = (int) Math.ceil(capacity / 0.75d) + 1;
        this.map = new LinkedHashMap<>(initialCapacity, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<K, V> eldest) {
                boolean evict = size() > LruCache.this.capacity;
                if (evict) {
                    evictions++;
                }
                return evict;
            }
        };
    }

    public Optional<V> get(K key) {
        Objects.requireNonNull(key, "key");
        lock.lock();
        try {
            V value = map.get(key); // access-order: bu satır entry'yi listenin sonuna taşır
            if (value == null) {
                misses++;
                return Optional.empty();
            }
            hits++;
            return Optional.of(value);
        } finally {
            lock.unlock();
        }
    }

    public void put(K key, V value) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(value, "value"); // null değer "yok" ile karışır, kabul etmiyoruz
        lock.lock();
        try {
            map.put(key, value);
        } finally {
            lock.unlock();
        }
    }

    /**
     * Yoksa yükler. Yükleme kilidin dışında çalışır: aynı anahtar için iki thread aynı anda
     * yükleyebilir (stampede), ama yavaş bir yükleme diğer anahtarları bekletmez. Kazanan,
     * cache'e ilk yazan olur ve herkes aynı değeri görür.
     */
    public V getOrLoad(K key, Function<? super K, ? extends V> loader) {
        Optional<V> cached = get(key);
        if (cached.isPresent()) {
            return cached.get();
        }
        V loaded = Objects.requireNonNull(loader.apply(key), "loader returned null");
        lock.lock();
        try {
            V existing = map.putIfAbsent(key, loaded);
            return existing != null ? existing : loaded;
        } finally {
            lock.unlock();
        }
    }

    public Optional<V> remove(K key) {
        lock.lock();
        try {
            return Optional.ofNullable(map.remove(key));
        } finally {
            lock.unlock();
        }
    }

    /** En eskiden en yeniye anahtarların kopyası. Canlı view dışarı verilmez. */
    public SequencedMap<K, V> snapshot() {
        lock.lock();
        try {
            return new LinkedHashMap<>(map);
        } finally {
            lock.unlock();
        }
    }

    public Stats stats() {
        lock.lock();
        try {
            return new Stats(map.size(), capacity, hits, misses, evictions);
        } finally {
            lock.unlock();
        }
    }

    public record Stats(int size, int capacity, long hits, long misses, long evictions) {
        public double hitRatio() {
            long total = hits + misses;
            return total == 0 ? 0d : (double) hits / total;
        }
    }
}
