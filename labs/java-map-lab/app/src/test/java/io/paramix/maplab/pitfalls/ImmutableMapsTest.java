package io.paramix.maplab.pitfalls;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Map.of, Map.ofEntries, Map.copyOf. */
class ImmutableMapsTest {

    @Test
    @DisplayName("Map.of değiştirilemez")
    void mapOfIsImmutable() {
        Map<String, Integer> m = Map.of("a", 1);

        assertThatThrownBy(() -> m.put("b", 2)).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> m.remove("a")).isInstanceOf(UnsupportedOperationException.class);
        // Değişiklik yapmayacak çağrılar bile reddedilir:
        assertThatThrownBy(() -> m.computeIfPresent("yok", (k, v) -> v)).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("Map.of null kabul etmez, null ile SORGU bile NPE fırlatır")
    void mapOfRejectsNullEvenInQueries() {
        Map<String, Integer> m = Map.of("a", 1, "b", 2);
        Map<String, Integer> hashMap = new HashMap<>(m);

        assertThatThrownBy(() -> Map.of("a", null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> m.containsKey(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> m.get(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> m.containsValue(null)).isInstanceOf(NullPointerException.class);

        // HashMap'te aynı sorgu sorunsuz: Map.of'a geçince eski kod patlayabilir.
        assertThat(hashMap.containsKey(null)).isFalse();
    }

    @Test
    @DisplayName("Map.of tekrar eden anahtarda IllegalArgumentException")
    void mapOfRejectsDuplicateKeys() {
        assertThatThrownBy(() -> Map.of("a", 1, "a", 2))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("duplicate key");
    }

    @Test
    @DisplayName("10'dan fazla çift için Map.ofEntries + Map.entry")
    void ofEntriesForMoreThanTenPairs() {
        Map<Integer, String> m = Map.ofEntries(
                Map.entry(1, "a"), Map.entry(2, "b"), Map.entry(3, "c"), Map.entry(4, "d"),
                Map.entry(5, "e"), Map.entry(6, "f"), Map.entry(7, "g"), Map.entry(8, "h"),
                Map.entry(9, "i"), Map.entry(10, "j"), Map.entry(11, "k"));

        assertThat(m).hasSize(11);
        // Map.entry de değişmez ve null almaz:
        assertThatThrownBy(() -> Map.entry(1, "x").setValue("y")).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> Map.entry(null, "x")).isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("Map.copyOf: kaynak zaten değişmezse kopyalamaz, aynı nesneyi döner")
    void copyOfReturnsSameInstanceForImmutableSource() {
        Map<String, Integer> immutable = Map.of("a", 1);
        Map<String, Integer> mutable = new HashMap<>(immutable);

        assertThat(Map.copyOf(immutable)).isSameAs(immutable);
        assertThat(Map.copyOf(mutable)).isNotSameAs(mutable).isEqualTo(mutable);
    }

    @Test
    @DisplayName("Map.copyOf null değerli map'te NPE")
    void copyOfRejectsNullValues() {
        Map<String, Integer> withNull = new HashMap<>();
        withNull.put("a", null);

        assertThatThrownBy(() -> Map.copyOf(withNull)).isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("Map.of'un iterasyon sırası ekleme sırası değildir")
    void mapOfIterationOrderIsNotInsertionOrder() {
        // Sıra JVM her başladığında rastgele bir tuzla belirlenir (ImmutableCollections.SALT).
        // Bu yüzden 'şu sırada gelir' diye test yazılamaz; ancak ekleme sırasının korunduğu
        // varsayımı yanlıştır. Çok sayıda anahtarda ekleme sırasıyla birebir aynı çıkması pratikte imkansız.
        Map.Entry<String, Integer>[] entries = new Map.Entry[10];
        for (int i = 0; i < 10; i++) {
            entries[i] = Map.entry("k" + i, i);
        }
        Map<String, Integer> m = Map.ofEntries(entries);

        assertThat(m.keySet()).containsExactlyInAnyOrder("k0", "k1", "k2", "k3", "k4", "k5", "k6", "k7", "k8", "k9");
        // Sıralı ihtiyaç varsa: LinkedHashMap ya da TreeMap.
    }
}
