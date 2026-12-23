package io.paramix.maplab.ring;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ConsistentHashRingTest {

    private static final int KEYS = 100_000;

    @Test
    @DisplayName("Boş halka: sahip yok")
    void emptyRing() {
        assertThat(new ConsistentHashRing<String>(10).nodeFor("x")).isEmpty();
    }

    @Test
    @DisplayName("Sanal düğümlerle yük dengeli dağılır (her düğüm ortalamanın ±%15'inde)")
    void distributesEvenly() {
        ConsistentHashRing<String> ring = ringOf(200, "n1", "n2", "n3", "n4");

        Map<String, Integer> load = new HashMap<>();
        for (int i = 0; i < KEYS; i++) {
            load.merge(ring.nodeFor("user-" + i).orElseThrow(), 1, Integer::sum);
        }

        int expected = KEYS / 4;
        assertThat(load).hasSize(4);
        assertThat(load.values()).allSatisfy(count ->
                assertThat(count).isBetween((int) (expected * 0.85), (int) (expected * 1.15)));
    }

    @Test
    @DisplayName("Düğüm eklenince anahtarların ~1/(n+1)'i taşınır ve sadece yeni düğüme gider")
    void addingNodeMovesOnlyItsShare() {
        ConsistentHashRing<String> ring = ringOf(200, "n1", "n2", "n3", "n4");
        Map<String, String> before = assignments(ring);

        ring.addNode("n5");
        Map<String, String> after = assignments(ring);

        int moved = 0;
        for (String key : before.keySet()) {
            if (!before.get(key).equals(after.get(key))) {
                moved++;
                assertThat(after.get(key)).isEqualTo("n5"); // eski düğümler arasında karışma yok
            }
        }
        // Mod-N hashing'de bu oran ~%80 olurdu.
        assertThat((double) moved / KEYS).isBetween(0.15, 0.25);
    }

    @Test
    @DisplayName("Düğüm çıkarılınca sadece onun anahtarları taşınır")
    void removingNodeMovesOnlyItsKeys() {
        ConsistentHashRing<String> ring = ringOf(200, "n1", "n2", "n3", "n4");
        Map<String, String> before = assignments(ring);

        ring.removeNode("n2");
        Map<String, String> after = assignments(ring);

        assertThat(ring.pointCount()).isEqualTo(600);
        for (String key : before.keySet()) {
            if (!before.get(key).equals("n2")) {
                assertThat(after.get(key)).isEqualTo(before.get(key));
            }
        }
        assertThat(after.values()).doesNotContain("n2");
    }

    @Test
    @DisplayName("Replikalar: saat yönünde farklı fiziksel düğümler, ilk replika sahibin kendisi")
    void replicasAreDistinctPhysicalNodes() {
        ConsistentHashRing<String> ring = ringOf(50, "n1", "n2", "n3", "n4");

        for (int i = 0; i < 1_000; i++) {
            String key = "k" + i;
            var replicas = ring.replicasFor(key, 3);
            assertThat(replicas).hasSize(3).doesNotHaveDuplicates();
            assertThat(replicas.iterator().next()).isEqualTo(ring.nodeFor(key).orElseThrow());
        }
        assertThat(ring.replicasFor("k", 10)).hasSize(4); // düğüm sayısından fazlası istenemez
    }

    private static ConsistentHashRing<String> ringOf(int virtualNodes, String... nodes) {
        ConsistentHashRing<String> ring = new ConsistentHashRing<>(virtualNodes);
        for (String node : nodes) {
            ring.addNode(node);
        }
        return ring;
    }

    private static Map<String, String> assignments(ConsistentHashRing<String> ring) {
        Map<String, String> result = HashMap.newHashMap(KEYS);
        for (int i = 0; i < KEYS; i++) {
            result.put("user-" + i, ring.nodeFor("user-" + i).orElseThrow());
        }
        return result;
    }
}
