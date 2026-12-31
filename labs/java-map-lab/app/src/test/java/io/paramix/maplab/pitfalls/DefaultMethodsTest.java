package io.paramix.maplab.pitfalls;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.ConcurrentModificationException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Java 8'de Map'e eklenen default metotlar ve null'la ilgili sürprizleri. */
class DefaultMethodsTest {

    @Test
    @DisplayName("getOrDefault: anahtar null'a bağlıysa default değil null döner")
    void getOrDefaultReturnsNullForNullMapping() {
        Map<String, String> m = new HashMap<>();
        m.put("a", null);

        assertThat(m.getOrDefault("a", "X")).isNull();
        assertThat(m.getOrDefault("b", "X")).isEqualTo("X");
    }

    @Test
    @DisplayName("putIfAbsent: null'a bağlı anahtarı 'yok' sayar ve üzerine yazar")
    void putIfAbsentOverwritesNullMapping() {
        Map<String, String> m = new HashMap<>();
        m.put("a", null);

        assertThat(m.putIfAbsent("a", "Y")).isNull();     // önceki değer null
        assertThat(m).containsEntry("a", "Y");             // ama yazdı
        assertThat(m.putIfAbsent("a", "Z")).isEqualTo("Y"); // şimdi dokunmaz
        assertThat(m).containsEntry("a", "Y");
    }

    @Test
    @DisplayName("computeIfAbsent: fonksiyon null dönerse hiçbir şey eklenmez")
    void computeIfAbsentWithNullResultAddsNothing() {
        Map<String, Integer> m = new HashMap<>();

        Integer result = m.computeIfAbsent("k", k -> null);

        assertThat(result).isNull();
        assertThat(m).doesNotContainKey("k");
    }

    @Test
    @DisplayName("computeIfAbsent: değer null ise de hesaplar (null = yok)")
    void computeIfAbsentTreatsNullValueAsAbsent() {
        Map<String, Integer> m = new HashMap<>();
        m.put("k", null);

        m.computeIfAbsent("k", k -> 42);

        assertThat(m).containsEntry("k", 42);
    }

    @Test
    @DisplayName("computeIfAbsent: multimap için tek satır")
    void computeIfAbsentAsMultimap() {
        Map<String, List<Integer>> byCustomer = new HashMap<>();

        byCustomer.computeIfAbsent("ali", k -> new ArrayList<>()).add(1);
        byCustomer.computeIfAbsent("ali", k -> new ArrayList<>()).add(2);
        byCustomer.computeIfAbsent("ayse", k -> new ArrayList<>()).add(3);

        assertThat(byCustomer).containsEntry("ali", List.of(1, 2)).containsEntry("ayse", List.of(3));
    }

    @Test
    @DisplayName("HashMap.computeIfAbsent içinde map'i değiştirmek (recursive memo) CME fırlatır")
    void recursiveComputeIfAbsentOnHashMapThrows() {
        Map<Integer, Long> cache = new HashMap<>();

        class Fib {
            long fib(int n) {
                return cache.computeIfAbsent(n, k -> k < 2 ? k : fib(k - 1) + fib(k - 2));
            }
        }

        assertThatThrownBy(() -> new Fib().fib(10)).isInstanceOf(ConcurrentModificationException.class);
    }

    @Test
    @DisplayName("computeIfPresent / compute: null dönmek entry'yi siler")
    void returningNullFromRemappingRemoves() {
        Map<String, Integer> stock = new HashMap<>(Map.of("elma", 1, "armut", 5));

        stock.computeIfPresent("elma", (k, v) -> v - 1 == 0 ? null : v - 1);
        stock.compute("armut", (k, v) -> null);
        stock.compute("kiraz", (k, v) -> null); // yoktu, yine yok: hata değil

        assertThat(stock).isEmpty();
    }

    @Test
    @DisplayName("compute: anahtar yoksa v null gelir, kontrol etmezsen NPE")
    void computeReceivesNullForAbsentKey() {
        Map<String, Integer> counts = new HashMap<>();

        assertThatThrownBy(() -> counts.compute("x", (k, v) -> v + 1)).isInstanceOf(NullPointerException.class);

        counts.compute("x", (k, v) -> v == null ? 1 : v + 1);
        assertThat(counts).containsEntry("x", 1);
    }

    @Test
    @DisplayName("merge: sayaç ve birleştirme için en kısa yol")
    void mergeCountsAndConcatenates() {
        Map<String, Integer> counts = new HashMap<>();
        for (String w : "a b a c a b".split(" ")) {
            counts.merge(w, 1, Integer::sum);
        }
        Map<Integer, String> tags = new HashMap<>();
        tags.merge(1, "java", (old, neu) -> old + "," + neu);
        tags.merge(1, "map", (old, neu) -> old + "," + neu);

        assertThat(counts).containsExactlyInAnyOrderEntriesOf(Map.of("a", 3, "b", 2, "c", 1));
        assertThat(tags).containsEntry(1, "java,map");
    }

    @Test
    @DisplayName("merge: değer parametresi null olamaz, remapping null dönerse siler")
    void mergeNullRules() {
        Map<String, Integer> m = new HashMap<>(Map.of("a", 1));

        assertThatThrownBy(() -> m.merge("a", null, Integer::sum)).isInstanceOf(NullPointerException.class);

        m.merge("a", 1, (old, neu) -> null);
        assertThat(m).doesNotContainKey("a");
    }

    @Test
    @DisplayName("merge: anahtar null'a bağlıysa remapping çağrılmaz, değer doğrudan yazılır")
    void mergeOnNullMappingSkipsFunction() {
        Map<String, Integer> m = new HashMap<>();
        m.put("a", null);

        m.merge("a", 7, (old, neu) -> {
            throw new AssertionError("çağrılmamalı");
        });

        assertThat(m).containsEntry("a", 7);
    }

    @Test
    @DisplayName("Koşullu remove/replace: sadece beklenen değerse değiştirir")
    void conditionalRemoveAndReplace() {
        Map<String, String> m = new HashMap<>(Map.of("k", "v1"));

        assertThat(m.remove("k", "baska")).isFalse();
        assertThat(m.replace("k", "baska", "v2")).isFalse();
        assertThat(m.replace("k", "v1", "v2")).isTrue();
        assertThat(m.replace("yok", "v")).isNull();     // put'tan farkı: anahtar yoksa eklemez
        assertThat(m).containsOnlyKeys("k").containsEntry("k", "v2");
        assertThat(m.remove("k", "v2")).isTrue();
        assertThat(m).isEmpty();
    }

    @Test
    @DisplayName("replaceAll: bütün değerleri yerinde dönüştürür")
    void replaceAllTransformsValues() {
        Map<String, String> m = new HashMap<>(Map.of("a", "  x ", "b", "y  "));

        m.replaceAll((k, v) -> k + "=" + v.strip());

        assertThat(m).containsEntry("a", "a=x").containsEntry("b", "b=y");
    }
}
