package io.paramix.maplab.ring;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentSkipListMap;

/**
 * Sanal düğümlü consistent hashing halkası.
 *
 * <p>Halka bir {@link NavigableMap}: anahtar hash'i, değer düğüm. Bir anahtarın sahibi,
 * hash'inden büyük-eşit ilk noktadır ({@code ceilingEntry}); halkanın sonundaysa başa sarılır
 * ({@code firstEntry}). {@link ConcurrentSkipListMap} kullanıldığı için okuma kilitsiz ve
 * thread-safe; düğüm eklerken okuyan thread'ler bozuk bir ağaç görmez.
 */
public final class ConsistentHashRing<N> {

    private final int virtualNodes;
    private final NavigableMap<Long, N> ring = new ConcurrentSkipListMap<>();

    public ConsistentHashRing(int virtualNodes) {
        if (virtualNodes <= 0) {
            throw new IllegalArgumentException("virtualNodes must be positive: " + virtualNodes);
        }
        this.virtualNodes = virtualNodes;
    }

    public void addNode(N node) {
        Objects.requireNonNull(node, "node");
        for (int i = 0; i < virtualNodes; i++) {
            N previous = ring.putIfAbsent(hash(node + "#" + i), node);
            if (previous != null && !previous.equals(node)) {
                // 64 bit'te çakışma pratikte olmaz, ama olursa sessizce üzerine yazmak yerine söyle.
                throw new IllegalStateException("hash collision between " + previous + " and " + node);
            }
        }
    }

    public void removeNode(N node) {
        // values() canlı bir view: removeIf halkadan siler. Kopya alıp tek tek silmeye gerek yok.
        ring.values().removeIf(node::equals);
    }

    public Optional<N> nodeFor(String key) {
        if (ring.isEmpty()) {
            return Optional.empty();
        }
        long h = hash(key);
        Map.Entry<Long, N> owner = ring.ceilingEntry(h);
        if (owner == null) {
            owner = ring.firstEntry(); // halkanın sonu: başa sar
        }
        return Optional.of(owner.getValue());
    }

    /**
     * Replikasyon için saat yönünde ilk {@code count} <b>farklı</b> fiziksel düğüm.
     * {@code tailMap} ve {@code headMap} canlı view'lar, kopya almadan halkayı iki parçada dolaşır.
     */
    public Set<N> replicasFor(String key, int count) {
        Set<N> replicas = new LinkedHashSet<>();
        if (ring.isEmpty() || count <= 0) {
            return replicas;
        }
        long h = hash(key);
        collect(ring.tailMap(h, true).values(), replicas, count);
        collect(ring.headMap(h, false).values(), replicas, count);
        return replicas;
    }

    public Set<N> nodes() {
        return Set.copyOf(ring.values());
    }

    public int pointCount() {
        return ring.size();
    }

    private static <N> void collect(Collection<N> source, Set<N> target, int count) {
        for (N node : source) {
            if (target.size() == count) {
                return;
            }
            target.add(node);
        }
    }

    static long hash(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("MD5").digest(value.getBytes(StandardCharsets.UTF_8));
            return ByteBuffer.wrap(digest).getLong();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("MD5 is required by every JDK", e);
        }
    }
}
