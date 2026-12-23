# Hangi Map?

```mermaid
flowchart TD
    A[Map lazım] --> B{Birden çok thread<br/>yazıyor mu?}
    B -- Evet --> C{Sıralı / aralık<br/>sorgusu lazım mı?}
    C -- Evet --> D[ConcurrentSkipListMap]
    C -- Hayır --> E[ConcurrentHashMap]
    B -- Hayır --> F{Kurulduktan sonra<br/>değişecek mi?}
    F -- Hayır --> G{null var mı?}
    G -- Hayır --> H["Map.of / Map.copyOf"]
    G -- Evet --> I["Collections.unmodifiableMap(new HashMap)<br/>(kaynağı dışarı verme)"]
    F -- Evet --> J{Anahtar enum mu?}
    J -- Evet --> K[EnumMap]
    J -- Hayır --> L{Sıra önemli mi?}
    L -- "Sıralı (değere göre)" --> M[TreeMap]
    L -- "Ekleme / erişim sırası" --> N["LinkedHashMap<br/>(accessOrder=true → LRU)"]
    L -- Hayır --> O{Eşitlik?}
    O -- "equals" --> P["HashMap<br/>(HashMap.newHashMap(n))"]
    O -- "== (kimlik)" --> Q[IdentityHashMap]
    O -- "Anahtar GC ile gitsin" --> R[WeakHashMap]
```

| İhtiyaç | Seçim | Bu lab'da |
|---|---|---|
| Sayaç | `merge(k, 1, Integer::sum)` | `Frequencies.count`, `StockLedger.restock` |
| Multimap | `computeIfAbsent(k, x -> new ArrayList<>()).add(v)`, concurrent'ta `compute` | `InvertedIndex` |
| Aralık / "en yakın" | `floorEntry`, `ceilingEntry`, `subMap` | `PriceTariff`, `ConsistentHashRing` |
| Eskiyi sil | `headMap(cutoff).clear()` | `SlidingWindowCounter` |
| LRU | `LinkedHashMap(.., .., true)` + `removeEldestEntry` | `LruCache` |
| Memoization | `ConcurrentHashMap<K, CompletableFuture<V>>` + `putIfAbsent` | `Memoizer` |
