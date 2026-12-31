# Java Map Lab

**`java.util.Map`'in az bilinen metotları ve en çok yanlış bilinen davranışları, testlerle kanıtlanarak:** `getOrDefault` neden null döner, `compute` ne zaman siler, `Map.of` neden `containsKey(null)`'da patlar, `Collectors.toMap`'in iki sessiz bombası, `new HashMap<>(1000)` neden resize olur, access-order'da `get` neden CME fırlatır, `ConcurrentHashMap.computeIfAbsent` neyi kilitler. Sonra bu bilgiyle kurulmuş yedi gerçek bileşen: LRU cache, consistent hashing halkası, fiyat tarifesi, inverted index, memoizer, flash sale stoğu, kayan pencere sayacı.

> Bu bir challenge değil, bir laboratuvar. Framework yok: sadece JDK 21, JUnit 5 ve AssertJ. Konu `Map`'in kendisi.

---

## Nasıl okunmalı?

1. **[docs/01-default-metotlar-ve-viewlar.md](docs/01-default-metotlar-ve-viewlar.md)**: Java 8 default metotları (`getOrDefault`, `putIfAbsent`, `compute*`, `merge`, koşullu `remove`/`replace`), null'ın tutarsız yorumu, canlı view'lar.
2. **[docs/02-olusturma-ve-toplama.md](docs/02-olusturma-ve-toplama.md)**: `Map.of` / `copyOf` kuralları, `Collectors.toMap` tuzakları, kapasite, anahtar sözleşmesi, `EnumMap` / `IdentityHashMap` / `WeakHashMap`.
3. **[docs/03-sirali-mapler.md](docs/03-sirali-mapler.md)**: `SequencedMap` (Java 21), `NavigableMap` aralık sorguları ve canlı range view'ları, `LinkedHashMap` ile LRU.
4. **[docs/04-eszamanlilik.md](docs/04-eszamanlilik.md)**: Tek thread'de CME, `ConcurrentHashMap`'in garantisi ve sınırı, check-then-act, `computeIfAbsent`'ın bin kilidi, doğru memoization, concurrent multimap.

Hangi `Map`'i seçmeli: [design/hangi-map.md](design/hangi-map.md).

## Bölüm 1: Tuzaklar

| # | Konu | En şaşırtıcı bulgu | Test |
|---|---|---|---|
| 1 | **Default metotlar** | `put("a", null)` sonrası `getOrDefault("a", "X")` → `null`; `putIfAbsent` ise üzerine yazar | [`DefaultMethodsTest`](app/src/test/java/io/paramix/maplab/pitfalls/DefaultMethodsTest.java) (13) |
| 2 | **Canlı view'lar** | `values().removeIf` map'ten siler; `unmodifiableMap` kaynağı değişince değişir | [`LiveViewsTest`](app/src/test/java/io/paramix/maplab/pitfalls/LiveViewsTest.java) (6) |
| 3 | **`Map.of` ailesi** | `Map.of(...).containsKey(null)` → NPE; iterasyon sırası JVM'den JVM'e değişir | [`ImmutableMapsTest`](app/src/test/java/io/paramix/maplab/pitfalls/ImmutableMapsTest.java) (7) |
| 4 | **`Collectors.toMap`** | Tekrar eden anahtarda ISE, null değerde NPE | [`CollectorsToMapTest`](app/src/test/java/io/paramix/maplab/pitfalls/CollectorsToMapTest.java) (6) |
| 5 | **Hashing ve anahtarlar** | `new HashMap<>(1000)` 1000 elemanda resize olur; değişen anahtar kaybolur; case-insensitive TreeMap `equals` simetrisini bozar | [`HashingAndKeysTest`](app/src/test/java/io/paramix/maplab/pitfalls/HashingAndKeysTest.java) (10) |
| 6 | **`SequencedMap`** | `putLast` var olan anahtarı taşır, `put` taşımaz; `reversed()` bir view | [`SequencedMapTest`](app/src/test/java/io/paramix/maplab/pitfalls/SequencedMapTest.java) (6) |
| 7 | **`NavigableMap`** | `headMap(60).clear()` asıl map'ten siler; `firstEntry().setValue` UOE | [`NavigableMapTest`](app/src/test/java/io/paramix/maplab/pitfalls/NavigableMapTest.java) (8) |
| 8 | **CME** | Tek thread'de; access-order `LinkedHashMap`'te `get` bile | [`ConcurrentModificationTest`](app/src/test/java/io/paramix/maplab/pitfalls/ConcurrentModificationTest.java) (7) |
| 9 | **`ConcurrentHashMap`** | Check-then-act güncelleme kaybeder; `computeIfAbsent` aynı bin'deki başka anahtarı bekletir ve aynı bin'e recursive yazınca `Recursive update` | [`ConcurrentHashMapTest`](app/src/test/java/io/paramix/maplab/pitfalls/ConcurrentHashMapTest.java) (8) |

## Bölüm 2: Map'le kurulan bileşenler

| Bileşen | Kullandığı Map tekniği | Gerçek hayattan | Kod · Test |
|---|---|---|---|
| **LRU cache** | `LinkedHashMap` access-order + `removeEldestEntry`, okuma da kilitli, yükleme kilit dışında | Ürün detayı cache'i | [`LruCache`](app/src/main/java/io/paramix/maplab/lru/LruCache.java) · [`LruCacheTest`](app/src/test/java/io/paramix/maplab/lru/LruCacheTest.java) (5) |
| **Consistent hashing** | `ConcurrentSkipListMap`, `ceilingEntry` + başa sarma, `tailMap`/`headMap` ile replikalar | Cache/shard yönlendirme | [`ConsistentHashRing`](app/src/main/java/io/paramix/maplab/ring/ConsistentHashRing.java) · [`ConsistentHashRingTest`](app/src/test/java/io/paramix/maplab/ring/ConsistentHashRingTest.java) (5) |
| **Fiyat tarifesi** | `floorEntry`, `higherEntry`, `subMap`, `tailMap().clear()`, copy-on-write | "1 Mart'tan itibaren fiyat 120" | [`PriceTariff`](app/src/main/java/io/paramix/maplab/tariff/PriceTariff.java) · [`PriceTariffTest`](app/src/test/java/io/paramix/maplab/tariff/PriceTariffTest.java) (5) |
| **Inverted index** | `compute` ile ekleme, `computeIfPresent` → `null` ile boş küme temizliği | Ürün/doküman arama | [`InvertedIndex`](app/src/main/java/io/paramix/maplab/index/InvertedIndex.java) · [`InvertedIndexTest`](app/src/test/java/io/paramix/maplab/index/InvertedIndexTest.java) (4) |
| **Memoizer** | `ConcurrentHashMap<K, CompletableFuture<V>>`, `putIfAbsent`, `remove(k, v)` | Pahalı hesap/rapor cache'i | [`Memoizer`](app/src/main/java/io/paramix/maplab/memo/Memoizer.java) · [`MemoizerTest`](app/src/test/java/io/paramix/maplab/memo/MemoizerTest.java) (4) |
| **Flash sale stoğu** | `computeIfPresent` ile atomik kontrol+düşüm, `merge`, `replace(k, old, new)`, `remove(k, 0)`, `reduceValuesToLong` | 100 adet PS6, 1.000 alıcı | [`StockLedger`](app/src/main/java/io/paramix/maplab/stock/StockLedger.java) · [`StockLedgerTest`](app/src/test/java/io/paramix/maplab/stock/StockLedgerTest.java) (6) |
| **Kayan pencere** | `ConcurrentSkipListMap`, `headMap(cutoff).clear()`, `computeIfAbsent` + `LongAdder` | Rate limit, "son 1 dk hata sayısı" | [`SlidingWindowCounter`](app/src/main/java/io/paramix/maplab/window/SlidingWindowCounter.java) · [`SlidingWindowCounterTest`](app/src/test/java/io/paramix/maplab/window/SlidingWindowCounterTest.java) (3) |
| **Sayma / top-K** | `merge`, `Map.Entry.comparingByValue`, `groupingBy`, 4 argümanlı `toMap` | En çok aranan kelimeler | [`Frequencies`](app/src/main/java/io/paramix/maplab/freq/Frequencies.java) · [`FrequenciesTest`](app/src/test/java/io/paramix/maplab/freq/FrequenciesTest.java) (4) |

### Akılda kalacak tek cümleler

1. **Map'e null değer koyma.** `getOrDefault`, `putIfAbsent`, `merge` null'ı birbirinden farklı yorumlar.
2. **`compute*` ve `merge`'de `null` dönmek = entry'yi sil.** Bu bir araç, bilmezsen bir bug.
3. **`keySet()`, `values()`, `entrySet()`, `headMap()`, `reversed()` kopya değil, canlı view.** Dışarı verme, ama silmek için kullan.
4. **`Map.of` null'la sorguyu bile reddeder ve sıra garantisi vermez.**
5. **`Collectors.toMap`'e her zaman merge fonksiyonu ver.**
6. **`new HashMap<>(n)` n eleman için değil.** `HashMap.newHashMap(n)`.
7. **Anahtar değişmez olmalı.** Değişen anahtar map'te kalır ama bulunamaz.
8. **CME için ikinci thread gerekmez.** Access-order'da `get` bile yeter.
9. **`ConcurrentHashMap` çağrıları atomik, çağrı dizileri değil.** Check-then-act yerine `merge` / `compute` / `replace(k, old, new)`.
10. **`computeIfAbsent`'a kısa, map'e dokunmayan fonksiyon ver.** Pahalı ya da recursive iş için map'e future koy.

## Hızlı başlangıç

Java 21 ve Maven yeterli. Docker gerekmez.

```bash
cd app && mvn test
```

Tek bir konu:

```bash
cd app && mvn test -Dtest=ConcurrentHashMapTest
```

`HashingAndKeysTest.capacityIsNotExpectedSize`, `HashMap`'in iç tablosunu okumak için reflection kullanıyor. `pom.xml` surefire'a `--add-opens java.base/java.util=ALL-UNNAMED` veriyor. IDE'den çalıştırırken bu test için aynı JVM argümanı gerekir.

## Test sonuçları

107 test, 17 sınıf. `mvn -q -B test` art arda 5 kez çalıştırıldı, 5'i de yeşil. Ortam: Linux, OpenJDK 21.0.13, Maven 3.9.11.

Zamanlamaya dayanan testler kararlı olsun diye yarışlar latch'lerle zorlanıyor (`checkThenActLosesUpdates`, `slowComputeBlocksOtherKeysInSameBin`), kayan pencere testleri elle ilerletilen bir `Clock` kullanıyor. GC'ye bağlı tek test (`weakHashMapDropsUnreachableKeys`) 10 sn'ye kadar `System.gc()` ile yokluyor.

## Klasör yapısı

```
app/                       Maven projesi (Java 21, sadece JDK)
  src/main/java/io/paramix/maplab/
    lru/                   LruCache
    ring/                  ConsistentHashRing
    tariff/                PriceTariff
    index/                 InvertedIndex
    memo/                  Memoizer
    stock/                 StockLedger
    window/                SlidingWindowCounter
    freq/                  Frequencies
  src/test/java/io/paramix/maplab/
    pitfalls/              9 tuzak test sınıfı (71 test)
    <bileşen>/             8 bileşen test sınıfı (36 test)
docs/                      01 default metotlar · 02 oluşturma · 03 sıralı map'ler · 04 eşzamanlılık
design/hangi-map.md        Karar ağacı (Mermaid)
```
