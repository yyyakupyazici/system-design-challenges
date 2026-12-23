# 03 · Sıralı map'ler: SequencedMap, NavigableMap, LRU

Testler: [`SequencedMapTest`](../app/src/test/java/io/paramix/maplab/pitfalls/SequencedMapTest.java), [`NavigableMapTest`](../app/src/test/java/io/paramix/maplab/pitfalls/NavigableMapTest.java), [`ConcurrentModificationTest`](../app/src/test/java/io/paramix/maplab/pitfalls/ConcurrentModificationTest.java) (access-order kısmı).

## 1. `SequencedMap` (Java 21)

`LinkedHashMap`, `TreeMap`, `ConcurrentSkipListMap` artık ortak bir "baş/son" API'sine sahip:

```java
m.firstEntry();  m.lastEntry();
m.pollFirstEntry();  m.pollLastEntry();   // al ve sil
m.putFirst(k, v);  m.putLast(k, v);       // sadece LinkedHashMap
m.reversed();                             // ters VIEW, kopya değil
m.sequencedKeySet();  m.sequencedValues();  m.sequencedEntrySet();
```

Dört ince nokta:

- `putLast("b", 20)` var olan anahtarı **sona taşır**. Düz `put` ise yerini değiştirmez (`plainPutKeepsPosition`).
- `reversed().putFirst(...)` asıl map'in **sonuna** ekler: ters görünümün başı, asıl map'in sonu.
- `TreeMap.putFirst` `UnsupportedOperationException`: sırayı comparator belirler, sen değil.
- `firstEntry()` bir snapshot döner, `setValue` desteklenmez.

## 2. `NavigableMap`: aralık sorguları

```java
grades.floorEntry(84)        // <= 84 olan en büyük
grades.ceilingKey(61)        // >= 61 olan en küçük
grades.lowerKey(85)          // < 85
grades.higherKey(85)         // > 85, yoksa null (istisna değil)

grades.headMap(60)           // < 60        (to HARİÇ)
grades.tailMap(70)           // >= 70       (from DAHİL)
grades.subMap(50, 85)        // [50, 85)
grades.subMap(50, false, 85, true) // (50, 85]
grades.descendingMap()
```

Varsayılan sınırlar `[from, to)`: alışkanlık olarak doğru ama "85 dahil mi?" sorusunun cevabı her seferinde açıkça boolean parametreyle verilmeli.

### Range view'ları canlı

```java
grades.headMap(60).clear();   // 60'tan küçük her şeyi sil: tek satır, kopya yok
```

[`SlidingWindowCounter`](../app/src/main/java/io/paramix/maplab/window/SlidingWindowCounter.java) eski kovaları böyle siliyor, [`PriceTariff.cancelFrom`](../app/src/main/java/io/paramix/maplab/tariff/PriceTariff.java) gelecek değişiklikleri `tailMap(from, true).clear()` ile iptal ediyor.

View'ın aralığı dışına yazmak `IllegalArgumentException: key out of range` (`viewRejectsOutOfRangeKeys`).

### Entry'ler: snapshot mı canlı mı?

| Nereden | `setValue` |
|---|---|
| `firstEntry`, `floorEntry`, `ceilingEntry`, `pollFirstEntry`... | `UnsupportedOperationException` (snapshot) |
| `entrySet().iterator().next()` | Çalışır, map'e yazar |

## 3. Gerçek kullanımlar

| Problem | Çözüm | Kod |
|---|---|---|
| "Şu tarihten itibaren fiyat X", fatura dönemindeki fiyatlar | `floorEntry`, `higherEntry`, `subMap` | [`PriceTariff`](../app/src/main/java/io/paramix/maplab/tariff/PriceTariff.java) |
| Consistent hashing: anahtarın düğümü, replikalar | `ceilingEntry` + `firstEntry` (başa sar), `tailMap` + `headMap` | [`ConsistentHashRing`](../app/src/main/java/io/paramix/maplab/ring/ConsistentHashRing.java) |
| Kayan pencere sayacı / rate limit | `headMap(cutoff).clear()`, `tailMap(cutoff)` toplamı | [`SlidingWindowCounter`](../app/src/main/java/io/paramix/maplab/window/SlidingWindowCounter.java) |
| Zamanlanmış işler | `pollFirstEntry` ile kuyruk | `pollAsPriorityQueue` |
| Not tablosu, vergi dilimi, IP aralığı | `floorEntry` | `lookups` |

`ConsistentHashRingTest` iki sayıyı ölçüyor: 4 düğüm × 200 sanal düğümle her düğüm ortalamanın ±%15'inde yük alıyor; 5. düğüm eklenince anahtarların ~%20'si taşınıyor ve **hepsi yeni düğüme** gidiyor. `hash % N` ile bu oran ~%80 olurdu.

`PriceTariff` copy-on-write: yazma yeni bir `TreeMap` kurup `volatile` alana koyar, okuyucular kilitsiz ve tutarlı bir sürüm görür. `pricesBetween` alanı **bir kez** okuyup iki sorguyu aynı sürüm üzerinde yapar. İki ayrı okuma iki farklı sürüm görebilirdi.

## 4. `LinkedHashMap` ile LRU

```java
new LinkedHashMap<>(16, 0.75f, true) {          // true = access-order
    protected boolean removeEldestEntry(Map.Entry<K, V> e) {
        return size() > max;
    }
};
```

Access-order modunun sürprizleri:

- **`get()` yapısal değişikliktir.** Entry'yi listenin sonuna taşır, `modCount`'u artırır. `keySet()` üzerinde dönerken `get` çağırmak `ConcurrentModificationException` verir (`accessOrderGetIsStructural`).
- `getOrDefault` ve `putIfAbsent` (değer değişmese bile) de erişim sayılır. `containsKey` sayılmaz (`accessOrderSideEffects`).
- Bu yüzden thread-safe sarmalarken **okuma da yazma kilidi** ister. `ReadWriteLock`'un read kilidi altında `get` çağırmak iki okuyucuya aynı anda listeyi değiştirtir ve bağlı listeyi bozar.

[`LruCache`](../app/src/main/java/io/paramix/maplab/lru/LruCache.java) bunları kapatıyor: tek `ReentrantLock`, yükleme kilidin dışında (yavaş yükleme diğer anahtarları bekletmez, `slowLoadDoesNotBlockOtherKeys`), dışarıya canlı view değil kopya, isabet/ıskalama/atma sayaçları.
