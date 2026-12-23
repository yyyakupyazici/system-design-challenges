package io.paramix.maplab.freq;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class FrequenciesTest {

    private final List<String> words = Arrays.asList("map put get map merge map get compute put map".split(" "));

    @Test
    @DisplayName("count: merge ile sayma")
    void counts() {
        assertThat(Frequencies.count(words)).containsExactlyInAnyOrderEntriesOf(
                Map.of("map", 4, "put", 2, "get", 2, "merge", 1, "compute", 1));
    }

    @Test
    @DisplayName("topK: sayıya göre azalan, eşitlikte anahtara göre deterministik")
    void topK() {
        var top = Frequencies.topK(Frequencies.count(words), 3);

        assertThat(top).containsExactly(Map.entry("map", 4), Map.entry("get", 2), Map.entry("put", 2));
        assertThat(Frequencies.topK(Map.of("a", 1), 5)).hasSize(1);
        assertThat(Frequencies.topK(Map.of("a", 1), 0)).isEmpty();
    }

    @Test
    @DisplayName("invert: aynı değere sahip anahtarlar kaybolmaz (toMap'in patladığı yer)")
    void invert() {
        var inverted = Frequencies.invert(Frequencies.count(words));

        assertThat(inverted.keySet()).containsExactly(1, 2, 4);
        assertThat(inverted.get(2)).containsExactlyInAnyOrder("get", "put");
        assertThat(inverted.get(1)).containsExactlyInAnyOrder("merge", "compute");
    }

    @Test
    @DisplayName("indexByLastWins: sıra korunur, çakışmada sonuncu kazanır")
    void indexByLastWins() {
        record Event(String id, int version) {
        }
        var events = List.of(new Event("a", 1), new Event("b", 1), new Event("a", 2));

        var latest = Frequencies.indexByLastWins(events, Event::id);

        assertThat(latest.keySet()).containsExactly("a", "b");
        assertThat(latest.get("a").version()).isEqualTo(2);
    }
}
