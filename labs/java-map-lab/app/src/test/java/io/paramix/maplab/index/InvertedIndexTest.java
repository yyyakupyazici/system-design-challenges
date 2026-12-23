package io.paramix.maplab.index;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class InvertedIndexTest {

    @Test
    @DisplayName("AND araması: bütün terimleri içeren dokümanlar")
    void searchAll() {
        InvertedIndex index = new InvertedIndex();
        index.index(1, "Java Map tuzakları");
        index.index(2, "Java Stream tuzakları");
        index.index(3, "Kotlin Map");

        assertThat(index.searchAll("java tuzakları")).containsExactlyInAnyOrder(1L, 2L);
        assertThat(index.searchAll("map")).containsExactlyInAnyOrder(1L, 3L);
        assertThat(index.searchAll("java kotlin")).isEmpty();
        assertThat(index.searchAll("olmayan")).isEmpty();
    }

    @Test
    @DisplayName("Silinen dokümanın terimleri boş küme olarak kalmaz")
    void removalLeavesNoEmptySets() {
        InvertedIndex index = new InvertedIndex();
        index.index(1, "ORD-1001 iade");
        index.index(2, "ORD-1002 iade");

        index.remove(1, "ORD-1001 iade");

        assertThat(index.termSizes()).containsOnlyKeys("ord", "1002", "iade");
        index.remove(2, "ORD-1002 iade");
        assertThat(index.termCount()).isZero();
    }

    @Test
    @DisplayName("Türkçe locale'de bile büyük/küçük harf eşleşir (Locale.ROOT)")
    void caseFoldingIsLocaleIndependent() {
        Locale original = Locale.getDefault();
        try {
            Locale.setDefault(Locale.forLanguageTag("tr-TR"));
            InvertedIndex index = new InvertedIndex();
            index.index(1, "TITLE");

            assertThat(index.searchAll("title")).containsExactly(1L);
            assertThat("TITLE".toLowerCase()).isEqualTo("tıtle"); // tuzak: default locale
        } finally {
            Locale.setDefault(original);
        }
    }

    @Test
    @DisplayName("Aynı terime eşzamanlı ekleme ve silme: hiçbir ekleme kaybolmaz")
    void concurrentAddAndRemoveOnSameTerm() throws Exception {
        InvertedIndex index = new InvertedIndex();
        int rounds = 20_000;
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            // Thread A sürekli geçici bir doküman ekleyip siliyor: terim kümesi defalarca boşalıp siliniyor.
            Future<?> churn = pool.submit(() -> {
                for (int i = 0; i < rounds; i++) {
                    index.index(-1, "sıcak");
                    index.remove(-1, "sıcak");
                }
            });
            // Thread B aynı terime kalıcı dokümanlar ekliyor.
            Future<?> writer = pool.submit(() -> {
                for (long doc = 0; doc < rounds; doc++) {
                    index.index(doc, "sıcak");
                }
            });
            churn.get(30, TimeUnit.SECONDS);
            writer.get(30, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }

        assertThat(index.docsFor("sıcak")).hasSize(rounds).doesNotContain(-1L);
    }
}
