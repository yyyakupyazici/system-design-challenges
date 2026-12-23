package io.paramix.maplab.index;

import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Terim → doküman kimlikleri. Thread-safe bir multimap ve onun iki klasik hatası.
 *
 * <p><b>Hata 1, boş küme sızıntısı:</b> doküman silinince terimin kümesi boşalır ama anahtar map'te
 * kalır. Milyonlarca tek seferlik terim (ör. sipariş numarası) belleği doldurur.
 * Çözüm: {@code computeIfPresent} içinde küme boşalınca {@code null} dön, entry silinsin.
 *
 * <p><b>Hata 2, ekleme ile silme yarışı:</b>
 * <pre>
 *   index.computeIfAbsent(term, k -> newKeySet()).add(doc);   // A: kümeyi aldı, henüz eklemedi
 *   index.computeIfPresent(term, (k, s) -> s.isEmpty() ? null : s); // B: boş gördü, entry'yi sildi
 *   // A şimdi map'te olmayan bir kümeye ekliyor: doc kayboldu
 * </pre>
 * Çözüm: ekleme de {@code compute} ile, aynı anahtar kilidi altında yapılır.
 */
public final class InvertedIndex {

    private final ConcurrentHashMap<String, Set<Long>> postings = new ConcurrentHashMap<>();

    public void index(long docId, String text) {
        for (String term : tokenize(text)) {
            postings.compute(term, (t, docs) -> {
                Set<Long> set = docs != null ? docs : ConcurrentHashMap.newKeySet();
                set.add(docId);
                return set;
            });
        }
    }

    public void remove(long docId, String text) {
        for (String term : tokenize(text)) {
            postings.computeIfPresent(term, (t, docs) -> {
                docs.remove(docId);
                return docs.isEmpty() ? null : docs; // null → entry silinir, boş küme kalmaz
            });
        }
    }

    /** Bütün terimleri içeren dokümanlar (AND). En küçük kümeden başlayıp daraltır. */
    public Set<Long> searchAll(String query) {
        List<Set<Long>> sets = tokenize(query).stream()
                .map(term -> postings.getOrDefault(term, Set.of())) // CHM'de null değer yok, getOrDefault güvenli
                .sorted(Comparator.comparingInt(Set::size))
                .toList();
        if (sets.isEmpty() || sets.getFirst().isEmpty()) {
            return Set.of();
        }
        Set<Long> result = new HashSet<>(sets.getFirst());
        for (int i = 1; i < sets.size() && !result.isEmpty(); i++) {
            result.retainAll(sets.get(i));
        }
        return Set.copyOf(result);
    }

    public Set<Long> docsFor(String term) {
        Set<Long> docs = postings.get(term.toLowerCase(Locale.ROOT));
        return docs == null ? Set.of() : Set.copyOf(docs);
    }

    public int termCount() {
        return postings.size();
    }

    public Map<String, Integer> termSizes() {
        Map<String, Integer> sizes = new java.util.TreeMap<>();
        postings.forEach((term, docs) -> sizes.put(term, docs.size()));
        return sizes;
    }

    static Set<String> tokenize(String text) {
        if (text == null || text.isBlank()) {
            return Set.of();
        }
        // Locale.ROOT: Türkçe locale'de "TITLE".toLowerCase() "tıtle" olur, arama tutmaz.
        return new HashSet<>(Arrays.asList(text.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+")))
                .stream().filter(s -> !s.isEmpty()).collect(java.util.stream.Collectors.toUnmodifiableSet());
    }
}
