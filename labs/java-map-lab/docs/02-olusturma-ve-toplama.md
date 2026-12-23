# 02 · Map.of, Collectors.toMap, kapasite ve anahtarlar

Testler: [`ImmutableMapsTest`](../app/src/test/java/io/paramix/maplab/pitfalls/ImmutableMapsTest.java), [`CollectorsToMapTest`](../app/src/test/java/io/paramix/maplab/pitfalls/CollectorsToMapTest.java), [`HashingAndKeysTest`](../app/src/test/java/io/paramix/maplab/pitfalls/HashingAndKeysTest.java).

## 1. `Map.of` ailesi

| | `Map.of` / `ofEntries` / `copyOf` | `Collections.unmodifiableMap` |
|---|---|---|
| Değiştirilebilir mi? | Hayır, hiçbir yoldan | View üzerinden hayır, kaynak üzerinden evet |
| Null anahtar/değer | **NPE** | Kaynak ne izin veriyorsa |
| `containsKey(null)`, `get(null)` | **NPE** | `false` / `null` |
| Tekrar eden anahtar | `IllegalArgumentException` | - |
| İterasyon sırası | **Her JVM başlangıcında farklı** | Kaynağınki |

İki az bilinen kural:

- **Sorgu da patlar.** `HashMap`'ten `Map.of`'a geçen kodda `map.containsKey(null)` artık NPE fırlatır. Null olabilecek bir parametreyle sorgu yapan eski kod üretimde patlar.
- **Değişiklik yapmayacak çağrı da reddedilir.** `Map.of("a", 1).computeIfPresent("yok", ...)` `UnsupportedOperationException` verir, anahtar olmasa bile.

`Map.of` iterasyon sırası JVM başlarken seçilen bir tuzla (`ImmutableCollections.SALT`) belirlenir. Aynı JVM'de tutarlı, bir sonrakinde farklı. "Bende yeşil, CI'da kırmızı" testlerin klasik sebebi. Sıra gerekiyorsa `LinkedHashMap` ya da `TreeMap`.

`Map.copyOf(m)`: `m` zaten değişmez bir map ise **kopyalamaz**, aynı nesneyi döner. Savunmacı kopya için ucuz.

## 2. `Collectors.toMap`'in iki sessiz bombası

```java
users.stream().collect(Collectors.toMap(User::email, User::name));
```

1. **Tekrar eden anahtar** → `IllegalStateException: Duplicate key a@x.com (attempted merging values Ali and Ali Yeni)`. Test verisinde hiç çıkmaz, üretimde ilk tekrarda çıkar.
2. **Null değer** → `NullPointerException`. `HashMap` null'ı kabul etse de: `toMap` içeride `Map.merge` (ya da null kontrolü) kullanıyor.

Güvenli kalıp:

```java
users.stream().collect(Collectors.toMap(
    User::email, User::name,
    (first, second) -> second,  // çakışma politikası açık
    LinkedHashMap::new));       // dönüş tipi ve sıra açık
```

`toMap`'in dönüş tipi belgede belirtilmez (bugün `HashMap`). Değişebilir bir map'e güveniyorsan fabrikayı ver, değişmez istiyorsan `toUnmodifiableMap`.

Bir anahtara birden çok değer düşüyorsa `toMap` yanlış araç: `groupingBy(key, TreeMap::new, counting())` ya da `mapping(...)`. Ters çevirme (değer → anahtarlar) örneği: [`Frequencies.invert`](../app/src/main/java/io/paramix/maplab/freq/Frequencies.java).

## 3. Kapasite: `new HashMap<>(1000)` 1000 eleman için değil

Constructor'daki sayı **bucket tablosunun** boyu (2'nin üssüne yuvarlanır), beklenen eleman sayısı değil. Varsayılan load factor 0,75: tablo dolmadan, %75'te büyür.

| | Başlangıç tablosu | 1000 eleman sonrası | Resize |
|---|---|---|---|
| `new HashMap<>(1000)` | 1024 | 2048 | **Evet** (768. elemanda, bütün entry'ler yeniden dağıtılır) |
| `HashMap.newHashMap(1000)` (Java 19+) | 2048 | 2048 | Hayır |

`capacityIsNotExpectedSize` bunu reflection ile tablonun boyunu okuyarak kanıtlıyor. Java 19 öncesi: `new HashMap<>((int) Math.ceil(n / 0.75))`.

## 4. Anahtar sözleşmesi

Hash tabanlı her yapı (HashMap, HashSet, ConcurrentHashMap) anahtardan iki şey ister:

1. `a.equals(b)` ise `a.hashCode() == b.hashCode()`.
2. Anahtar map'teyken `equals`/`hashCode`'u **değişmemeli**.

| İhlal | Belirti | Test |
|---|---|---|
| `equals` var, `hashCode` yok | Eşit nesneyle `get` → `null` | `equalsWithoutHashCode` |
| Anahtar map'teyken değişti | Entry duruyor ama bulunamıyor, silinemiyor | `mutatedKeyIsLost`, `hashSetIsBackedByHashMap` |
| Hep aynı `hashCode` | Doğru ama yavaş. Comparable ise bin ağaca döner (O(log n)) | `constantHashCodeIsSlowButCorrect` |

Anahtar olarak `record`, `String`, `List.of(...)` gibi değişmez tipler kullan.

`TreeMap` ise `equals`/`hashCode`'a hiç bakmaz, sadece `compareTo`/`Comparator`'a bakar. `String.CASE_INSENSITIVE_ORDER` ile kurulan bir TreeMap'te `"Ali"` ve `"ALI"` tek anahtardır. Sonuç: `Map.equals` simetrisi bozulur, `Map.of("ali", 2).equals(tree)` true, `tree.equals(Map.of("ali", 2))` false (`treeMapUsesComparatorNotEquals`).

## 5. Özel implementasyonlar

| Sınıf | Ne zaman | Tuzak |
|---|---|---|
| `EnumMap` | Anahtar enum: dizi tabanlı, hızlı, ordinal sırası | - |
| `IdentityHashMap` | Graf dolaşırken "bu nesneyi gördüm mü", serileştirme | `equals`'ı yok sayar, `"key"` literal'i ile `new String("key")` ayrı anahtar |
| `WeakHashMap` | Nesneye iliştirilmiş meta veri, nesne ölünce gitsin | Değer anahtarı tutarsa **asla** toplanmaz (`weakHashMapValueReferencingKeyLeaks`). String literal anahtarlar da toplanmaz |
