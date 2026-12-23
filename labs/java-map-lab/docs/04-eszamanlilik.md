# 04 · Eşzamanlılık: CME, ConcurrentHashMap ve atomik desenler

Testler: [`ConcurrentModificationTest`](../app/src/test/java/io/paramix/maplab/pitfalls/ConcurrentModificationTest.java), [`ConcurrentHashMapTest`](../app/src/test/java/io/paramix/maplab/pitfalls/ConcurrentHashMapTest.java), [`StockLedgerTest`](../app/src/test/java/io/paramix/maplab/stock/StockLedgerTest.java), [`InvertedIndexTest`](../app/src/test/java/io/paramix/maplab/index/InvertedIndexTest.java), [`MemoizerTest`](../app/src/test/java/io/paramix/maplab/memo/MemoizerTest.java).

## 1. `ConcurrentModificationException` tek thread'de de olur

İsim yanıltıcı: bu istisna "iterasyon sürerken map yapısal olarak değişti" demek, ikinci bir thread gerekmez.

| Döngü içinde | Sonuç |
|---|---|
| `map.remove(key)` | CME |
| `map.put(yeniAnahtar, v)` | CME |
| `map.put(varOlanAnahtar, v)` | **CME yok**: değer değiştirmek yapısal değil |
| `iterator.remove()`, `entrySet().removeIf(...)` | Güvenli |
| Access-order `LinkedHashMap.get(key)` | **CME**: get yapısal ([03 §4](03-sirali-mapler.md#4-linkedhashmap-ile-lru)) |
| `ConcurrentHashMap` üzerinde her şey | CME yok: iterator "weakly consistent" |

CME bir **garanti değil**, "en iyi çaba" bir hata tespitidir. Birden çok thread'in `HashMap`'e yazdığı durumda CME gelmeyebilir; onun yerine veri sessizce kaybolur.

## 2. `ConcurrentHashMap` neyi garanti eder?

**Her tek çağrıyı** atomik yapar. **Çağrıların toplamını yapmaz.**

```java
int current = counter.get("hits");      // A: 0 okur     B: 0 okur
counter.put("hits", current + 1);       // A: 1 yazar    B: 1 yazar   → bir artış kayıp
```

`checkThenActLosesUpdates` bu yarışı iki latch ile garantiye alıp sonucu 2 yerine 1 olarak gösteriyor. Aynı iş `merge` ile 8 thread × 10.000'de tam 80.000 (`mergeIsAtomic`).

| Yanlış (iki çağrı) | Doğru (tek atomik çağrı) |
|---|---|
| `if (!m.containsKey(k)) m.put(k, v)` | `m.putIfAbsent(k, v)` |
| `m.put(k, m.get(k) + 1)` | `m.merge(k, 1, Integer::sum)` |
| `if (m.get(k) >= q) m.put(k, m.get(k) - q)` | `m.computeIfPresent(k, (key, v) -> v >= q ? v - q : v)` |
| `if (m.get(k).equals(old)) m.put(k, neu)` | `m.replace(k, old, neu)` |
| `if (m.get(k) == 0) m.remove(k)` | `m.remove(k, 0)` |

Null neden yasak? `get` `null` döndüğünde "yok" mu "değeri null" mu ayırt etmek için `containsKey` çağırman gerekir. Bu iki çağrının arasında başka bir thread map'i değiştirebilir. Doug Lea bu belirsizliği baştan kaldırdı.

`size()` concurrent ortamda yaklaşık bir değer. Büyük map'lerde `mappingCount()` (long) kullan.

## 3. Flash sale: `StockLedger`

[`StockLedger.reserve`](../app/src/main/java/io/paramix/maplab/stock/StockLedger.java) kontrolü ve düşmeyi tek bir `computeIfPresent` içinde yapıyor. Sonucu lambda'dan dışarı çıkarmak için tek elemanlı bir dizi kullanıyor: lambda aynı anahtarın kilidi altında çalıştığı için güvenli. `flashSaleNeverOversells`: 1.000 sanal thread, 100 stok, tam 100 satış.

Diğer kararlar:

- Stok 0'a inince entry **silinmiyor**. "Tükendi" ile "böyle ürün yok" farklı cevaplar.
- `release` `computeIfPresent` kullanıyor: ürün kaldırıldıktan sonra gelen bir iade onu geri yaratmasın (`releaseDoesNotResurrect`). `merge` kullansaydı yaratırdı.
- `restock` `Math::addExact` ile topluyor: taşmada istisna, ve istisna olunca değer değişmiyor.

## 4. `computeIfAbsent` kilit altında çalışır

`ConcurrentHashMap.computeIfAbsent` fonksiyonu **bin kilidi** altında çalıştırır. Bunun üç sonucu var, üçü de testli:

1. **Atomik:** 8 thread aynı anahtar için çağırsa da fonksiyon 1 kez çalışır (`computeIfAbsentRunsOnce`). Bu iyi taraf.
2. **Bekletir:** yavaş bir fonksiyon (DB, HTTP), **aynı bin'e düşen başka anahtarlara** yazanları da bekletir. Test `"Aa"` ve `"BB"` kullanıyor (ikisinin de `hashCode`'u 2112): `"Aa"`'nın yüklemesi sürerken `put("BB")` bekliyor, `get("BB")` beklemiyor (`slowComputeBlocksOtherKeysInSameBin`).
3. **Recursive güncelleme patlar:** fonksiyon içinde aynı bin'e `computeIfAbsent` → `IllegalStateException: Recursive update` (`recursiveComputeIfAbsentInSameBinThrows`). Farklı bin'e düşerse çalışır. Yani hata anahtarların hash'ine göre bazen çıkar, bazen çıkmaz. Java 8'de bu durum sonsuz döngüye giriyordu.

Kural: `computeIfAbsent`'a kısa, yan etkisiz, map'e dokunmayan bir fonksiyon ver.

## 5. Doğru memoization: `Memoizer`

[`Memoizer`](../app/src/main/java/io/paramix/maplab/memo/Memoizer.java) map'e değer değil bir `CompletableFuture` koyar:

```java
CompletableFuture<V> mine = new CompletableFuture<>();
CompletableFuture<V> existing = cache.putIfAbsent(key, mine);   // yer atomik ayrılır
if (existing == null) { mine.complete(fn.apply(key)); }         // hesap kilidin DIŞINDA
else { existing.join(); }                                        // diğerleri aynı future'ı bekler
```

| Özellik | Test |
|---|---|
| Recursive fonksiyon çalışır, her `n` bir kez hesaplanır (fib(90) = 91 hesap) | `recursiveFibonacci` |
| 16 thread aynı anahtarı ister, hesap 1 kez | `computesOncePerKeyUnderContention` |
| Hata cache'lenmez, `remove(key, mine)` ile temizlenir | `failuresAreNotCached` |
| `a → b → a` döngüsü deadlock yerine `IllegalStateException` | `cyclicDependencyIsDetected` |

## 6. Concurrent multimap: `InvertedIndex`

```java
index.computeIfAbsent(term, k -> ConcurrentHashMap.newKeySet()).add(doc);   // ❌ yarış var
```

Bu satır iki adım: kümeyi al, sonra ekle. Arada başka bir thread aynı terimin son dokümanını silip boşalan kümenin entry'sini kaldırırsa, ekleme **map'te olmayan** bir kümeye yapılır ve kaybolur.

[`InvertedIndex`](../app/src/main/java/io/paramix/maplab/index/InvertedIndex.java) eklemeyi de `compute` içinde yapıyor, silmeyi `computeIfPresent` içinde yapıp küme boşalınca `null` dönüyor. İkisi aynı anahtar kilidi altında sıralanıyor. `concurrentAddAndRemoveOnSameTerm`: bir thread terimi 20.000 kez yaratıp silerken diğeri 20.000 doküman ekliyor, hepsi yerinde.

Boş kümeleri silmenin sebebi bellek: sipariş numarası gibi tek seferlik terimler silindikten sonra boş kümeleriyle map'te kalırsa index sınırsız büyür (`removalLeavesNoEmptySets`).

Bonus: `"TITLE".toLowerCase()` Türkçe locale'de `"tıtle"`. Map anahtarı üretirken `toLowerCase(Locale.ROOT)` (`caseFoldingIsLocaleIndependent`).

## 7. Bulk işlemler

```java
long total = balances.reduceValuesToLong(1_000, Long::longValue, 0L, Long::sum);
String key = balances.search(1_000, (k, v) -> v > limit ? k : null);
balances.forEach(1_000, (k, v) -> ...);
```

İlk parametre paralellik eşiği: map bu sayıdan büyükse iş `ForkJoinPool.commonPool()`'a bölünür. `Long.MAX_VALUE` = hep sıralı, `1` = olabildiğince paralel. Sonuçlar concurrent değişikliklere karşı bir snapshot değildir.
