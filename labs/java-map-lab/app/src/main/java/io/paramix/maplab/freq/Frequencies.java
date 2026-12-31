package io.paramix.maplab.freq;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Sayma, ilk K, ters çevirme: günlük kodda en sık yazılan Map işleri ve doğru yazılışları. */
public final class Frequencies {

    private Frequencies() {
    }

    /** {@code merge(key, 1, Integer::sum)}: get + null kontrolü + put yerine tek atomik adım. */
    public static <T> Map<T, Integer> count(Iterable<T> items) {
        Map<T, Integer> counts = new HashMap<>();
        for (T item : items) {
            counts.merge(item, 1, Integer::sum);
        }
        return counts;
    }

    /**
     * En sık K eleman, O(n log k). Eşitlikte anahtara göre sırala: aksi halde HashMap'in
     * iterasyon sırası sonuca sızar ve aynı girdi farklı çalıştırmalarda farklı sonuç verebilir.
     */
    public static <T extends Comparable<? super T>> List<Map.Entry<T, Integer>> topK(Map<T, Integer> counts, int k) {
        if (k <= 0) {
            return List.of();
        }
        Comparator<Map.Entry<T, Integer>> byRank = Map.Entry.<T, Integer>comparingByValue()
                .reversed()
                .thenComparing(Map.Entry.comparingByKey());
        // Min-heap: kökte "en kötü" eleman. Sıralamanın tersi.
        PriorityQueue<Map.Entry<T, Integer>> heap = new PriorityQueue<>(k + 1, byRank.reversed());
        for (Map.Entry<T, Integer> e : counts.entrySet()) {
            heap.offer(Map.entry(e.getKey(), e.getValue())); // HashMap entry'si değil, değişmez kopya
            if (heap.size() > k) {
                heap.poll();
            }
        }
        List<Map.Entry<T, Integer>> result = new ArrayList<>(heap);
        result.sort(byRank);
        return result;
    }

    /**
     * Değer → anahtarlar. {@code Collectors.toMap(Map.Entry::getValue, Map.Entry::getKey)} burada
     * aynı değere sahip iki anahtarda {@code IllegalStateException} verir. Doğrusu {@code groupingBy}.
     */
    public static <K, V extends Comparable<? super V>> SortedMap<V, List<K>> invert(Map<K, V> map) {
        return map.entrySet().stream().collect(Collectors.groupingBy(
                Map.Entry::getValue,
                TreeMap::new,
                Collectors.mapping(Map.Entry::getKey, Collectors.toList())));
    }

    /**
     * Listeyi anahtara göre map'e çevirir, giriş sırasını korur, çakışmada sonuncuyu tutar.
     * 4 argümanlı {@code toMap}: merge fonksiyonu ve map fabrikası.
     */
    public static <K, T> Map<K, T> indexByLastWins(Collection<T> items, Function<T, K> keyFn) {
        return items.stream().collect(Collectors.toMap(keyFn, Function.identity(), (first, second) -> second,
                LinkedHashMap::new));
    }
}
