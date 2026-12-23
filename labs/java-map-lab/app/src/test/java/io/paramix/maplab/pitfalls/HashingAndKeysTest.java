package io.paramix.maplab.pitfalls;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.lang.reflect.Field;
import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.WeakHashMap;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Anahtarın equals/hashCode/compareTo sözleşmesi ve özel Map implementasyonları. */
class HashingAndKeysTest {

    @Test
    @DisplayName("new HashMap<>(1000) 1000 eleman için yetmez, HashMap.newHashMap(1000) yeter")
    void capacityIsNotExpectedSize() throws Exception {
        Map<Integer, Integer> byConstructor = new HashMap<>(1000);
        Map<Integer, Integer> byFactory = HashMap.newHashMap(1000);

        byConstructor.put(0, 0);
        byFactory.put(0, 0);
        int constructorTableAtStart = tableLength(byConstructor);
        int factoryTableAtStart = tableLength(byFactory);
        for (int i = 1; i < 1000; i++) {
            byConstructor.put(i, i);
            byFactory.put(i, i);
        }

        // 1024 * 0.75 = 768 elemanda eşik aşıldı, tablo 2048'e büyütülüp bütün entry'ler yeniden dağıtıldı.
        assertThat(constructorTableAtStart).isEqualTo(1024);
        assertThat(tableLength(byConstructor)).isEqualTo(2048);
        // Fabrika metodu baştan doğru boyu seçti: hiç resize yok.
        assertThat(factoryTableAtStart).isEqualTo(2048);
        assertThat(tableLength(byFactory)).isEqualTo(2048);
    }

    @Test
    @DisplayName("Mutable anahtar değişince entry map'te kalır ama bulunamaz")
    void mutatedKeyIsLost() {
        Map<List<Integer>, String> m = new HashMap<>();
        List<Integer> key = new ArrayList<>(List.of(1, 2));
        m.put(key, "x");

        key.add(3); // hashCode değişti

        assertThat(m).hasSize(1);
        assertThat(m.get(key)).isNull();
        assertThat(m.containsKey(List.of(1, 2))).isFalse(); // eski hash'e gider ama equals artık tutmaz
        assertThat(m.keySet().iterator().next()).isSameAs(key); // entry orada duruyor
    }

    @Test
    @DisplayName("equals var, hashCode yok: eşit nesneler ayrı entry olur")
    void equalsWithoutHashCode() {
        final class Money {
            final long cents;

            Money(long cents) {
                this.cents = cents;
            }

            @Override
            public boolean equals(Object o) {
                return o instanceof Money other && other.cents == cents;
            }
            // hashCode yok: Object.hashCode kimliğe göre
        }
        Map<Money, String> m = new HashMap<>();
        m.put(new Money(100), "bir lira");

        assertThat(new Money(100)).isEqualTo(new Money(100));
        assertThat(m.get(new Money(100))).isNull();
    }

    @Test
    @DisplayName("Kötü hashCode (hep aynı) doğruluğu bozmaz, Comparable anahtarlarda ağaç bin'e döner")
    void constantHashCodeIsSlowButCorrect() {
        record BadKey(int id) implements Comparable<BadKey> {
            @Override
            public int hashCode() {
                return 42;
            }

            @Override
            public int compareTo(BadKey o) {
                return Integer.compare(id, o.id);
            }
        }
        Map<BadKey, Integer> m = new HashMap<>();
        for (int i = 0; i < 10_000; i++) {
            m.put(new BadKey(i), i);
        }

        assertThat(m).hasSize(10_000);
        assertThat(m.get(new BadKey(9_999))).isEqualTo(9_999);
        // Bin'de 8'den fazla entry olunca liste kırmızı-siyah ağaca çevrilir (TREEIFY_THRESHOLD).
        // Comparable sayesinde arama O(n) yerine O(log n). Hash flooding'e karşı JDK'nın savunması bu.
    }

    @Test
    @DisplayName("TreeMap equals'a değil compareTo'ya bakar: büyük/küçük harf duyarsız iki anahtar tek entry")
    void treeMapUsesComparatorNotEquals() {
        Map<String, Integer> tree = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        Map<String, Integer> hash = new HashMap<>();
        for (Map<String, Integer> m : List.of(tree, hash)) {
            m.put("Ali", 1);
            m.put("ALI", 2);
        }

        assertThat(tree).hasSize(1).containsEntry("Ali", 2); // ilk anahtar kalır, değer güncellenir
        assertThat(hash).hasSize(2);
        assertThat(tree.containsKey("aLi")).isTrue();
        // İki map aynı içerikle eşit değil: Map.equals sözleşmesi equals'a göre tanımlı.
        // a.equals(b), a'nın anahtarlarını b.get ile arar: TreeMap "ali"yi bulur, Map.of "Ali"yi bulamaz.
        assertThat(Map.of("ali", 2).equals(tree)).isTrue();
        assertThat(tree.equals(Map.of("ali", 2))).isFalse(); // simetri bozuldu
    }

    @Test
    @DisplayName("IdentityHashMap: equals yerine ==")
    void identityHashMapUsesReferenceEquality() {
        String a = new String("key");
        String b = new String("key");
        Map<String, Integer> identity = new IdentityHashMap<>();
        identity.put(a, 1);
        identity.put(b, 2);

        assertThat(identity).hasSize(2);
        assertThat(identity.get("key")).isNull(); // literal başka bir nesne
        assertThat(identity.get(a)).isEqualTo(1);
    }

    @Test
    @DisplayName("WeakHashMap: anahtara başka referans kalmayınca entry kaybolur")
    void weakHashMapDropsUnreachableKeys() {
        Map<Object, String> weak = new WeakHashMap<>();
        weak.put(new Object(), "geçici");
        weak.put("literal", "kalıcı"); // string literal'leri sınıf sabit havuzu tutar, asla toplanmaz

        await().atMost(Duration.ofSeconds(10)).pollInterval(Duration.ofMillis(50)).until(() -> {
            System.gc();
            return weak.size() == 1;
        });

        assertThat(weak).containsOnlyKeys("literal");
    }

    @Test
    @DisplayName("WeakHashMap tuzağı: değer anahtarı tutarsa anahtar hiç toplanmaz")
    void weakHashMapValueReferencingKeyLeaks() {
        record Holder(Object key) {
        }
        Map<Object, Holder> weak = new WeakHashMap<>();
        Object key = new Object();
        weak.put(key, new Holder(key)); // değer güçlü referans, anahtarı tutuyor
        key = null;

        for (int i = 0; i < 5; i++) {
            System.gc();
        }

        assertThat(key).isNull();
        assertThat(weak).hasSize(1); // sızıntı: entry → değer → anahtar zinciri güçlü
    }

    @Test
    @DisplayName("EnumMap: ordinal sırasında, dizi tabanlı")
    void enumMapKeepsOrdinalOrder() {
        enum Status { NEW, PAID, SHIPPED, DELIVERED }
        Map<Status, Integer> counts = new EnumMap<>(Status.class);
        counts.put(Status.DELIVERED, 4);
        counts.put(Status.NEW, 1);
        counts.put(Status.SHIPPED, 3);

        assertThat(counts.keySet()).containsExactly(Status.NEW, Status.SHIPPED, Status.DELIVERED);
    }

    @Test
    @DisplayName("HashSet aslında HashMap: aynı tuzaklar orada da geçerli")
    void hashSetIsBackedByHashMap() {
        var set = new HashSet<List<Integer>>();
        List<Integer> element = new ArrayList<>(List.of(1));
        set.add(element);

        element.add(2);

        assertThat(set.contains(element)).isFalse();
        assertThat(set.remove(element)).isFalse(); // silinemiyor da
        assertThat(set).hasSize(1);
    }

    private static int tableLength(Map<?, ?> map) throws Exception {
        Field table = HashMap.class.getDeclaredField("table");
        table.setAccessible(true); // pom.xml: --add-opens java.base/java.util=ALL-UNNAMED
        Object[] buckets = (Object[]) table.get(map);
        return buckets == null ? 0 : buckets.length;
    }
}
