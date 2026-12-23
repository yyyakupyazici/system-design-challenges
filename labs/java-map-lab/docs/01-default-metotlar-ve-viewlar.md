# 01 · Default metotlar, null ve canlı view'lar

Bu belgedeki her davranış bir testle kanıtlı: [`DefaultMethodsTest`](../app/src/test/java/io/paramix/maplab/pitfalls/DefaultMethodsTest.java), [`LiveViewsTest`](../app/src/test/java/io/paramix/maplab/pitfalls/LiveViewsTest.java). JDK 21 ile çalıştırıldı.

## 1. Java 8 Map'e ne ekledi?

Java 8 öncesinde "yoksa ekle", "say", "varsa güncelle" hep aynı üç adımdı: `get`, null kontrolü, `put`. Hem uzun hem de concurrent bir map'te yanlış (bkz. [04](04-eszamanlilik.md)). Java 8 bunları tek çağrıya indirdi:

| Metot | Ne yapar | Fonksiyon `null` dönerse |
|---|---|---|
| `getOrDefault(k, d)` | Yoksa `d` | - |
| `putIfAbsent(k, v)` | Yoksa (ya da `null`'a bağlıysa) yazar, önceki değeri döner | - |
| `computeIfAbsent(k, f)` | Yoksa `f(k)` hesaplar, yazar, değeri döner | Hiçbir şey eklenmez |
| `computeIfPresent(k, f)` | Varsa `f(k, v)` ile günceller | **Entry silinir** |
| `compute(k, f)` | Her durumda `f(k, v)`, `v` yoksa `null` gelir | **Entry silinir** |
| `merge(k, v, f)` | Yoksa `v` yazar, varsa `f(eski, v)` | **Entry silinir** |
| `remove(k, v)` | Sadece değer `v` ise siler | - |
| `replace(k, v)` | Sadece anahtar varsa yazar | - |
| `replace(k, eski, yeni)` | Sadece değer `eski` ise yazar (CAS) | - |
| `replaceAll(f)` | Bütün değerleri `f(k, v)` ile değiştirir | - |
| `forEach((k, v) -> ...)` | entrySet döngüsünün kısası | - |

## 2. Null, "yok" ile aynı şey değil (ama bazen öyle)

Map sözleşmesinin en tutarsız yeri burası. `HashMap` null değeri kabul eder, ama metotlar null değeri farklı yorumlar:

| Durum: `m.put("a", null)` sonrası | Sonuç | Yorum |
|---|---|---|
| `m.getOrDefault("a", "X")` | **`null`** | Anahtar var, default dönmez |
| `m.containsKey("a")` | `true` | |
| `m.putIfAbsent("a", "Y")` | **Yazar** | null = yok |
| `m.computeIfAbsent("a", k -> 42)` | **Hesaplar, yazar** | null = yok |
| `m.merge("a", 7, f)` | `f` çağrılmaz, 7 yazılır | null = yok |

Kural: **Map'e null değer koyma.** "Değer yok" demek istiyorsan anahtarı koyma. "Biliyoruz ki değer yok" (ör. negatif cache) demek istiyorsan `Optional.empty()` ya da bir sentinel değer koy. `ConcurrentHashMap` ve `Map.of` zaten null'ı reddeder.

## 3. `computeIfAbsent`'ın iki yüzü

**İyi yüzü:** multimap.

```java
byCustomer.computeIfAbsent(order.customerId(), k -> new ArrayList<>()).add(order);
```

`computeIfAbsent` hesaplanan **ya da var olan** değeri döner, bu yüzden zincirlenebilir. `putIfAbsent` ise *önceki* değeri döner, ilk seferde `null`: `putIfAbsent(k, new ArrayList<>()).add(x)` ilk çağrıda NPE verir.

**Kötü yüzü:** fonksiyonun içinde aynı map'i değiştirmek.

```java
long fib(int n) {
    return cache.computeIfAbsent(n, k -> k < 2 ? k : fib(k - 1) + fib(k - 2)); // ❌
}
```

Java 9'dan beri `HashMap.computeIfAbsent` fonksiyon dönünce `modCount`'a bakar; değiştiyse `ConcurrentModificationException` fırlatır (`recursiveComputeIfAbsentOnHashMapThrows`). Java 8'de bu kod sessizce bozuk bir map üretebiliyordu. `ConcurrentHashMap`'teki karşılığı daha tehlikeli, [04 §4](04-eszamanlilik.md#4-computeifabsent-kilit-altında-çalışır)'te.

Doğru çözüm: [`Memoizer`](../app/src/main/java/io/paramix/maplab/memo/Memoizer.java).

## 4. `compute` ailesinde `null` = sil

```java
stock.computeIfPresent("elma", (k, v) -> v - 1 == 0 ? null : v - 1); // 0 olunca entry gider
```

Bu bir özellik: "sayaç sıfırlanınca anahtarı temizle" tek satır olur ve atomiktir. Ama bilinmezse bug'dır: "değeri null yaptım" sanırken anahtar kaybolur.

`compute`'da anahtar yoksa `v` olarak `null` gelir. `(k, v) -> v + 1` ilk çağrıda NPE verir (`computeReceivesNullForAbsentKey`). Sayaç için `merge` kullan.

## 5. `merge`: en kullanışlısı

```java
counts.merge(word, 1, Integer::sum);                          // sayaç
tags.merge(id, tag, (old, neu) -> old + "," + neu);           // birleştirme
stock.merge(sku, qty, Math::addExact);                         // taşmayı yakalayan toplam
```

İki kural: `value` parametresi null olamaz (NPE), remapping `null` dönerse entry silinir.

## 6. Koşullu `remove` / `replace`

```java
m.remove("k", "beklenen");         // sadece değer eşitse sil
m.replace("k", "eski", "yeni");    // sadece değer eşitse değiştir
m.replace("k", "v");               // put'tan farkı: anahtar yoksa EKLEMEZ
```

Tek thread'de "kimse değiştirmediyse" kontrolü, `ConcurrentHashMap`'te ise optimistic locking (CAS) olarak çalışır. [`StockLedger.correct`](../app/src/main/java/io/paramix/maplab/stock/StockLedger.java) ve `Memoizer`'daki `cache.remove(key, mine)` bunu kullanıyor: "sadece hâlâ benim koyduğum future ise sil".

## 7. View'lar kopya değil

`keySet()`, `values()`, `entrySet()` map'in **canlı görünümleri**. Onlara yapılan silme map'ten siler:

```java
sessions.values().removeIf(ttl -> ttl < 0);           // süresi dolanları sil
headers.keySet().retainAll(Set.of("Accept", "X-Trace")); // whitelist
prices.entrySet().forEach(e -> e.setValue(e.getValue() * 2));
```

`add` desteklenmez (hangi değerle eklenecek?). Tek istisna `ConcurrentHashMap.keySet(defaultValue)`.

**Tuzak:** bir sınıfın `keySet()`'i dışarı vermesi, iç durumunu dışarıya açması demek (`exposedKeySetLeaksMutation`). Dışarıya `Set.copyOf(map.keySet())` ver.

**Tuzak 2:** `Collections.unmodifiableMap(source)` de bir view. "Değiştirilemez" sadece view üzerinden yazmayı engeller, `source` değişirse view da değişir (`unmodifiableMapIsAView`). Gerçek kopya için `Map.copyOf`.
