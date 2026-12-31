package io.paramix.maplab.pitfalls;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;
import java.util.NavigableMap;
import java.util.SortedMap;
import java.util.TreeMap;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** TreeMap'in range sorguları ve view'larının kuralları. */
class NavigableMapTest {

    private NavigableMap<Integer, String> grades;

    @BeforeEach
    void setUp() {
        // "En az şu puan → harf notu"
        grades = new TreeMap<>(Map.of(0, "FF", 50, "DD", 60, "CC", 70, "BB", 85, "AA"));
    }

    @Test
    @DisplayName("floor / ceiling / higher / lower")
    void lookups() {
        assertThat(grades.floorEntry(84).getValue()).isEqualTo("BB");  // <= 84
        assertThat(grades.floorKey(85)).isEqualTo(85);                 // eşit dahil
        assertThat(grades.lowerKey(85)).isEqualTo(70);                 // kesin küçük
        assertThat(grades.ceilingKey(61)).isEqualTo(70);               // >= 61
        assertThat(grades.higherKey(85)).isNull();                     // yok: null, istisna değil
        assertThat(grades.floorEntry(-1)).isNull();
    }

    @Test
    @DisplayName("headMap / tailMap / subMap: sınırların varsayılanı [from, to)")
    void rangeBoundaries() {
        assertThat(grades.headMap(60).keySet()).containsExactly(0, 50);             // to hariç
        assertThat(grades.headMap(60, true).keySet()).containsExactly(0, 50, 60);
        assertThat(grades.tailMap(70).keySet()).containsExactly(70, 85);            // from dahil
        assertThat(grades.subMap(50, 85).keySet()).containsExactly(50, 60, 70);
        assertThat(grades.subMap(50, false, 85, true).keySet()).containsExactly(60, 70, 85);
        assertThat(grades.descendingMap().firstKey()).isEqualTo(85);
    }

    @Test
    @DisplayName("Range view'ları canlı: view'dan silmek asıl map'ten siler, asıl map'e ekleme view'da görünür")
    void rangeViewsWriteThrough() {
        NavigableMap<Integer, String> passing = grades.tailMap(50, true);

        passing.remove(50);
        grades.put(95, "AA+");

        assertThat(grades).doesNotContainKey(50);
        assertThat(passing).containsKey(95);
        grades.headMap(60).clear(); // 60'tan küçük her şeyi tek satırda sil
        assertThat(grades.firstKey()).isEqualTo(60);
    }

    @Test
    @DisplayName("View'ın aralığı dışına ekleme IllegalArgumentException")
    void viewRejectsOutOfRangeKeys() {
        SortedMap<Integer, String> failing = grades.headMap(50);

        assertThatThrownBy(() -> failing.put(99, "?"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("out of range");
    }

    @Test
    @DisplayName("subMap(from > to) IllegalArgumentException")
    void invertedSubMapThrows() {
        assertThatThrownBy(() -> grades.subMap(85, 50)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("firstEntry/floorEntry snapshot döner: setValue desteklenmez. entrySet() ise canlı")
    void entrySnapshotsVsLiveEntries() {
        Map.Entry<Integer, String> snapshot = grades.firstEntry();
        assertThatThrownBy(() -> snapshot.setValue("X")).isInstanceOf(UnsupportedOperationException.class);

        Map.Entry<Integer, String> live = grades.entrySet().iterator().next();
        live.setValue("F");
        assertThat(grades.get(0)).isEqualTo("F");
    }

    @Test
    @DisplayName("pollFirstEntry ile öncelik kuyruğu gibi kullanmak")
    void pollAsPriorityQueue() {
        NavigableMap<Long, String> scheduled = new TreeMap<>(Map.of(300L, "c", 100L, "a", 200L, "b"));
        StringBuilder order = new StringBuilder();

        Map.Entry<Long, String> next;
        while ((next = scheduled.pollFirstEntry()) != null) {
            order.append(next.getValue());
        }

        assertThat(order).hasToString("abc");
        assertThat(scheduled).isEmpty();
    }

    @Test
    @DisplayName("TreeMap null anahtar kabul etmez (doğal sıralamada)")
    void treeMapRejectsNullKey() {
        assertThatThrownBy(() -> grades.put(null, "?")).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> grades.containsKey(null)).isInstanceOf(NullPointerException.class);
    }
}
