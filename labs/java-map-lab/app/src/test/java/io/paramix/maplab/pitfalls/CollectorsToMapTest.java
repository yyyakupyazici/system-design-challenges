package io.paramix.maplab.pitfalls;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class CollectorsToMapTest {

    record User(String email, String name, String city) {
    }

    private final List<User> users = List.of(
            new User("a@x.com", "Ali", "İstanbul"),
            new User("b@x.com", "Ayşe", "Ankara"),
            new User("a@x.com", "Ali Yeni", "İzmir"));

    @Test
    @DisplayName("Tekrar eden anahtarda IllegalStateException")
    void duplicateKeyThrows() {
        assertThatThrownBy(() -> users.stream().collect(Collectors.toMap(User::email, User::name)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Duplicate key a@x.com");
    }

    @Test
    @DisplayName("Değer null ise NPE (HashMap null'ı kabul etse bile)")
    void nullValueThrows() {
        List<User> withNullName = List.of(new User("c@x.com", null, "Bursa"));

        assertThatThrownBy(() -> withNullName.stream().collect(Collectors.toMap(User::email, User::name)))
                .isInstanceOf(NullPointerException.class);
        // merge fonksiyonu versiyonu da aynı: içeride Map.merge kullanıyor.
        assertThatThrownBy(() -> withNullName.stream()
                .collect(Collectors.toMap(User::email, User::name, (a, b) -> a, HashMap::new)))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("Null değerli bir map lazımsa: collect(HashMap::new, ...)")
    void collectWithHashMapAllowsNull() {
        List<User> withNullName = List.of(new User("c@x.com", null, "Bursa"));

        Map<String, String> m = withNullName.stream()
                .collect(HashMap::new, (map, u) -> map.put(u.email(), u.name()), Map::putAll);

        assertThat(m).containsEntry("c@x.com", null);
    }

    @Test
    @DisplayName("Güvenli versiyon: merge fonksiyonu + LinkedHashMap")
    void safeToMap() {
        Map<String, String> m = users.stream().collect(Collectors.toMap(
                User::email, User::name, (first, second) -> second, LinkedHashMap::new));

        assertThat(m).isInstanceOf(LinkedHashMap.class);
        assertThat(m.keySet()).containsExactly("a@x.com", "b@x.com");
        assertThat(m).containsEntry("a@x.com", "Ali Yeni");
    }

    @Test
    @DisplayName("toMap'in dönüş tipi belirtilmemiştir, HashMap varsayma")
    void toMapReturnTypeIsUnspecified() {
        Map<String, User> m = users.stream().skip(1).collect(Collectors.toMap(User::email, Function.identity()));
        Map<String, User> unmodifiable = users.stream().skip(1)
                .collect(Collectors.toUnmodifiableMap(User::email, Function.identity()));

        assertThat(m).hasSize(2); // bugün HashMap, sözleşme bunu garanti etmiyor
        assertThatThrownBy(() -> unmodifiable.put("z", null)).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("groupingBy: aynı anahtara birden çok değer, sıralı map ve alt toplayıcı")
    void groupingByWithDownstream() {
        Map<String, Long> countByEmail = users.stream()
                .collect(Collectors.groupingBy(User::email, TreeMap::new, Collectors.counting()));
        Map<Boolean, List<String>> byIstanbul = users.stream()
                .collect(Collectors.partitioningBy(u -> u.city().equals("İstanbul"),
                        Collectors.mapping(User::name, Collectors.toList())));

        assertThat(countByEmail).containsExactly(Map.entry("a@x.com", 2L), Map.entry("b@x.com", 1L));
        assertThat(byIstanbul.get(true)).containsExactly("Ali");
        assertThat(byIstanbul.get(false)).containsExactly("Ayşe", "Ali Yeni");
    }
}
