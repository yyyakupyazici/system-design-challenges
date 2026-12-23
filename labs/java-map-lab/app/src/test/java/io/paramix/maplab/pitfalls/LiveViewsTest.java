package io.paramix.maplab.pitfalls;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** keySet(), values(), entrySet() kopya değil: map'e geri yazarlar. */
class LiveViewsTest {

    @Test
    @DisplayName("values().removeIf map'ten siler")
    void valuesRemoveIfRemovesFromMap() {
        Map<String, Integer> sessions = new HashMap<>(Map.of("a", 10, "b", -1, "c", -5));

        sessions.values().removeIf(ttl -> ttl < 0);

        assertThat(sessions).containsOnlyKeys("a");
    }

    @Test
    @DisplayName("keySet().retainAll ile whitelist filtreleme")
    void keySetRetainAllFilters() {
        Map<String, String> headers = new HashMap<>(Map.of("Accept", "x", "Cookie", "secret", "X-Trace", "t"));

        headers.keySet().retainAll(Set.of("Accept", "X-Trace"));

        assertThat(headers).containsOnlyKeys("Accept", "X-Trace");
    }

    @Test
    @DisplayName("entrySet üzerinden setValue map'i günceller")
    void entrySetValueWritesThrough() {
        Map<String, Integer> prices = new HashMap<>(Map.of("a", 10, "b", 20));

        prices.entrySet().forEach(e -> e.setValue(e.getValue() * 2));

        assertThat(prices).containsEntry("a", 20).containsEntry("b", 40);
    }

    @Test
    @DisplayName("keySet view'ına ekleme yapılamaz")
    void keySetDoesNotSupportAdd() {
        Map<String, Integer> m = new HashMap<>();

        assertThatThrownBy(() -> m.keySet().add("x")).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("Dışarı verilen keySet, map'i değiştirme kapısıdır")
    void exposedKeySetLeaksMutation() {
        class Registry {
            private final Map<String, String> users = new HashMap<>(Map.of("admin", "root"));

            Set<String> userNames() {
                return users.keySet(); // ❌ canlı view
            }

            int size() {
                return users.size();
            }
        }
        Registry registry = new Registry();

        registry.userNames().clear();

        assertThat(registry.size()).isZero();
    }

    @Test
    @DisplayName("unmodifiableMap sadece bir view: alttaki map değişirse o da değişir")
    void unmodifiableMapIsAView() {
        Map<String, Integer> source = new HashMap<>(Map.of("a", 1));
        Map<String, Integer> readOnly = Collections.unmodifiableMap(source);
        Map<String, Integer> copy = Map.copyOf(source);

        source.put("b", 2);

        assertThat(readOnly).containsKey("b");       // değişti
        assertThat(copy).doesNotContainKey("b");     // gerçek kopya
        assertThatThrownBy(() -> readOnly.put("c", 3)).isInstanceOf(UnsupportedOperationException.class);
    }
}
