package io.paramix.maplab.pitfalls;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.SequencedMap;
import java.util.TreeMap;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Java 21: SequencedMap, LinkedHashMap ve TreeMap için ortak "baş/son" API'si. */
class SequencedMapTest {

    @Test
    @DisplayName("putFirst / putLast ve var olan anahtarı yeniden konumlandırma")
    void putFirstAndPutLastReposition() {
        SequencedMap<String, Integer> m = new LinkedHashMap<>();
        m.put("b", 2);
        m.put("c", 3);

        m.putFirst("a", 1);
        m.putLast("b", 20); // b zaten vardı: değeri güncellenir VE sona taşınır

        assertThat(m.sequencedKeySet()).containsExactly("a", "c", "b");
        assertThat(m.firstEntry()).isEqualTo(Map.entry("a", 1));
        assertThat(m.lastEntry()).isEqualTo(Map.entry("b", 20));
    }

    @Test
    @DisplayName("Dikkat: düz put var olan anahtarın yerini DEĞİŞTİRMEZ")
    void plainPutKeepsPosition() {
        SequencedMap<String, Integer> m = new LinkedHashMap<>();
        m.put("a", 1);
        m.put("b", 2);

        m.put("a", 10);

        assertThat(m.sequencedKeySet()).containsExactly("a", "b");
    }

    @Test
    @DisplayName("reversed() kopya değil, ters görünüm: üzerinden yazılan asıl map'e gider")
    void reversedIsAView() {
        SequencedMap<String, Integer> m = new LinkedHashMap<>();
        m.put("a", 1);
        m.put("b", 2);

        SequencedMap<String, Integer> reversed = m.reversed();
        reversed.putFirst("z", 26); // ters görünümün başı = asıl map'in sonu

        assertThat(reversed.sequencedKeySet()).containsExactly("z", "b", "a");
        assertThat(m.sequencedKeySet()).containsExactly("a", "b", "z");
    }

    @Test
    @DisplayName("pollFirstEntry / pollLastEntry: al ve sil, kuyruk gibi")
    void pollEntries() {
        SequencedMap<String, Integer> m = new LinkedHashMap<>(Map.of("x", 1));
        m.put("y", 2);

        assertThat(m.pollFirstEntry()).isEqualTo(Map.entry("x", 1));
        assertThat(m.pollLastEntry()).isEqualTo(Map.entry("y", 2));
        assertThat(m.pollFirstEntry()).isNull();
    }

    @Test
    @DisplayName("TreeMap de SequencedMap ama sırayı comparator belirler: putFirst desteklenmez")
    void treeMapRejectsPutFirst() {
        SequencedMap<String, Integer> tree = new TreeMap<>(Map.of("b", 2, "a", 1));

        assertThat(tree.firstEntry()).isEqualTo(Map.entry("a", 1));
        assertThatThrownBy(() -> tree.putFirst("z", 0)).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("firstEntry'den gelen entry değiştirilemez (snapshot)")
    void firstEntryIsUnmodifiableSnapshot() {
        SequencedMap<String, Integer> m = new LinkedHashMap<>(Map.of("a", 1));

        Map.Entry<String, Integer> first = m.firstEntry();

        assertThatThrownBy(() -> first.setValue(2)).isInstanceOf(UnsupportedOperationException.class);
    }
}
