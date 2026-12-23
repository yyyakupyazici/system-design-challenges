package io.paramix.maplab.pitfalls;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ConcurrentModificationException;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Tek thread'de bile ConcurrentModificationException: "concurrent" kelimesi yanıltıcı. */
class ConcurrentModificationTest {

    private static Map<String, Integer> sample(Map<String, Integer> target) {
        for (int i = 0; i < 5; i++) {
            target.put("k" + i, i);
        }
        return target;
    }

    @Test
    @DisplayName("for-each içinde map.remove CME fırlatır")
    void removeInsideForEachThrows() {
        Map<String, Integer> m = sample(new HashMap<>());

        assertThatThrownBy(() -> {
            for (String key : m.keySet()) {
                if (m.get(key) % 2 == 0) {
                    m.remove(key);
                }
            }
        }).isInstanceOf(ConcurrentModificationException.class);
    }

    @Test
    @DisplayName("iterator.remove() ya da removeIf güvenli")
    void iteratorRemoveIsSafe() {
        Map<String, Integer> a = sample(new HashMap<>());
        Map<String, Integer> b = sample(new HashMap<>());

        for (Iterator<Map.Entry<String, Integer>> it = a.entrySet().iterator(); it.hasNext(); ) {
            if (it.next().getValue() % 2 == 0) {
                it.remove();
            }
        }
        b.entrySet().removeIf(e -> e.getValue() % 2 == 0);

        assertThat(a).containsOnlyKeys("k1", "k3").isEqualTo(b);
    }

    @Test
    @DisplayName("Map.forEach içinde yeni anahtar eklemek CME")
    void putInsideMapForEachThrows() {
        Map<String, Integer> m = sample(new HashMap<>());

        assertThatThrownBy(() -> m.forEach((k, v) -> m.put(k + "-copy", v)))
                .isInstanceOf(ConcurrentModificationException.class);
    }

    @Test
    @DisplayName("Var olan anahtarın değerini put ile değiştirmek yapısal değişiklik değildir: CME yok")
    void replacingValueIsNotStructural() {
        Map<String, Integer> m = sample(new HashMap<>());

        for (String key : m.keySet()) {
            m.put(key, m.get(key) * 10);
        }

        assertThat(m.values()).containsExactlyInAnyOrder(0, 10, 20, 30, 40);
    }

    @Test
    @DisplayName("Access-order LinkedHashMap'te get() bile yapısal değişiklik: iterasyonda CME")
    void accessOrderGetIsStructural() {
        Map<String, Integer> lru = sample(new LinkedHashMap<>(16, 0.75f, true));

        assertThatThrownBy(() -> {
            for (String key : lru.keySet()) {
                lru.get(key); // entry'yi sona taşır
            }
        }).isInstanceOf(ConcurrentModificationException.class);
    }

    @Test
    @DisplayName("Access-order'da getOrDefault ve putIfAbsent da sırayı değiştirir, containsKey değiştirmez")
    void accessOrderSideEffects() {
        Map<String, Integer> lru = new LinkedHashMap<>(16, 0.75f, true);
        lru.put("a", 1);
        lru.put("b", 2);
        lru.put("c", 3);

        lru.containsKey("a");
        assertThat(lru.keySet()).containsExactly("a", "b", "c");

        lru.getOrDefault("a", 0);
        assertThat(lru.keySet()).containsExactly("b", "c", "a");

        lru.putIfAbsent("b", 99); // değer değişmedi ama erişim sayıldı
        assertThat(lru.keySet()).containsExactly("c", "a", "b");
    }

    @Test
    @DisplayName("ConcurrentHashMap iterasyonu 'weakly consistent': CME yok, ekleneni görebilir de göremeyebilir de")
    void concurrentHashMapIteratorNeverThrows() {
        Map<String, Integer> m = sample(new ConcurrentHashMap<>());

        for (String key : m.keySet()) {
            m.remove(key);
            m.put(key + "-new", 0);
        }

        assertThat(m.keySet()).allMatch(k -> k.endsWith("-new"));
    }
}
