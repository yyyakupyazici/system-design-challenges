# 08 · Performans ve tuzaklar

Kanıt: [`C08_PerformanceTest`](../app/src/test/java/io/paramix/jpqllab/C08_PerformanceTest.java) (10 test). SQL sayıları [`SqlCapture`](../app/src/main/java/io/paramix/jpqllab/support/SqlCapture.java) ile ölçüldü.

## 1. N+1 ve üç çözümü

```java
List<Department> depts = em.createQuery("select d from Department d", Department.class).getResultList();
depts.forEach(d -> d.getEmployees().size());   // her departman için ayrı SELECT
```

| Yöntem | SQL sayısı (4 departman) | Sayfalamayla uyumlu mu | Test |
|---|---|---|---|
| Hiçbir şey yapmamak | 1 + 4 = **5** | ✅ | `nPlusOneOnCollection` |
| `left join fetch d.employees` | **1** | ❌ koleksiyonda bellekte sayfalar | `fixWithJoinFetch` |
| `@EntityGraph` | **1** | ❌ aynı sorun | [07](07-spring-data-jpa.md) `entityGraph` |
| Batch fetching (`default_batch_fetch_size`, `@BatchSize`) | 1 + ⌈4/16⌉ = **2** | ✅ | `fixWithBatchFetching` |

Batch fetching "N sorgu" yerine `where department_id in (?, ?, ?, ?)` ile tek bir toplu sorgu atar. ManyToOne ilişkilerde ve sayfalanmış listelerde en güvenli varsayılandır. Global ayar `spring.jpa.properties.hibernate.default_batch_fetch_size: 16`. Lab bunu bilerek kapalı tutuyor, çünkü N+1'in görünmesi gerekiyor.

Bir de **EAGER** tuzağı var: `@ManyToOne` ve `@OneToOne` JPA'da varsayılan olarak `EAGER`'dır. JPQL sorgusu EAGER ilişkiyi fetch etmezse Hibernate her satır için ek bir sorgu atar. Lab'daki tüm ilişkiler bu yüzden `LAZY`. Kural: ilişkileri hep `LAZY` yap, gerektiği yerde sorgu bazında fetch et.

## 2. Koleksiyon fetch ve sayfalama

```java
em.createQuery("select d from Department d left join fetch d.employees order by d.code", Department.class)
  .setMaxResults(2).getResultList();
```

Join'li satırlarda `LIMIT 2` "2 departman" değil "2 satır" anlamına gelirdi. Bu yüzden Hibernate SQL'e limit **koymaz**: tüm satırları çeker, bellekte keser ve `HHH90003004: firstResult/maxResults specified with collection fetch; applying in memory` uyarısı loglar (`collectionFetchWithPagingIsInMemory`). 10 satırlık bir test tablosunda bu fark edilmez, 10 milyon satırlık bir üretim tablosunda OOM'a yol açar.

`hibernate.query.fail_on_pagination_over_collection_fetch: true` uyarıyı hataya çevirir. Üretim projelerinde açmayı düşünmeye değer.

**Çözüm: iki adım** (`twoStepPaging`):

```java
List<Long> ids = em.createQuery("select d.id from Department d order by d.code", Long.class)
                   .setFirstResult(offset).setMaxResults(size).getResultList();      // DB'de LIMIT
List<Department> page = em.createQuery(
        "select d from Department d left join fetch d.employees where d.id in :ids order by d.code", Department.class)
        .setParameter("ids", ids).getResultList();
```

## 3. Kartezyen çarpım

Ayşe'nin 3 skill'i ve 2 ataması var. İkisine birden join edince **6 satır** oluşur (`cartesianProduct`). Üç koleksiyon olsa çarpım daha da büyür. Hibernate 6'nın bellekte tekilleştirmesi bu satırların veritabanından **gelmesini** engellemez. Çözüm: koleksiyonları ayrı sorgularla ya da batch fetching ile yüklemek.

## 4. Sadece gerekeni oku

* DTO projection entity'den daha az kolon okur ve persistence context'e hiçbir şey koymaz (`dtoReadsLess`).
* `existsBy...` sorgusu `fetch first 1 rows` ile ilk satırda durur. `countBy... > 0` ise tüm eşleşmeleri sayar (`existsStopsEarly`).

## 5. IN listesi ve query plan cache

* Hibernate her farklı JPQL metni için bir plan cache girdisi tutar. `in (?, ?, ?)` ile `in (?, ?, ?, ?)` farklı SQL metinleridir. `hibernate.query.in_clause_parameter_padding: true` listeyi 2'nin kuvvetine tamamlar: 3 değer için 4 placeholder üretilir (`inClausePadding`). Böylece plan cache ve veritabanının statement cache'i şişmez.
* Aynı JPQL ikinci kez parse edilmez (`queryPlanCache`). Bu da sorguları **string birleştirerek kurmamak** için bir sebep daha: her farklı değer yeni bir plan demek.

## 6. Kontrol listesi

| Belirti | Muhtemel sebep | Bak |
|---|---|---|
| Liste sayfası yavaş, logda aynı SELECT tekrar ediyor | N+1 | §1 |
| `HHH90003004` uyarısı | Koleksiyon fetch + sayfalama | §2 |
| `MultipleBagFetchException` | İki `List` koleksiyonu aynı anda fetch | [02 §10](02-joinler.md#10-multiplebagfetchexception) |
| Sonuçta beklenenden fazla / tekrarlı satır | Koleksiyon join'i, EXISTS kullan | [04 §2](04-subquery.md) |
| `LazyInitializationException` | Transaction dışında lazy ilişki | Fetch et, DTO dön, `open-in-view` açma |
| Satırlar "kayboldu" | Implicit inner join, `<>` ve NULL, NOT IN ve NULL, keyset ve NULL | [01](01-temeller.md), [02](02-joinler.md), [04](04-subquery.md), [07](07-spring-data-jpa.md) |
| Bulk update'ten sonra eski değer görünüyor | Persistence context atlandı | [06 §3](06-yazma-ve-persistence-context.md) |
| H2'de geçen test PostgreSQL'de patlıyor | Dialect farkı (NULL sırası, union, kilit) | [05 §8](05-hql6-ileri.md#8-taşınabilirlik-sınırları) |

## 7. Kendini test et

1. `select e.firstName, e.department.name from Employee e` kaç satır döner, neden 12 değil?
2. `join` ile `join fetch` arasındaki fark ne? Hangisi N+1'i çözer?
3. Hibernate 6'da `select d from Department d join fetch d.employees` neden tekrarlı departman döndürmez? Veritabanı kaç satır gönderir?
4. `where e.salary <> 120000` neden contractor'ları getirmez?
5. `not in (select x.manager.id from Employee x)` neden boş döner? İki düzeltmesi ne?
6. `count(*)` ile `count(e)` LEFT JOIN'de neden farklı sonuç verir?
7. Bulk `update` sonrasında elindeki entity neden eski değeri gösterir? `@Modifying`'in hangi iki ayarı bunu çözer?
8. `update Project p set ...` ile `update versioned Project p set ...` farkı ne, neden önemli?
9. Koleksiyon fetch ile `setMaxResults(10)` birlikte kullanılınca SQL'de neden LIMIT olmaz? Çözümü ne?
10. `select ... union select ... order by 1` sorgusunda `order by` neye uygulanır?
11. Keyset sayfalamada sıralama kolonu neden NULL olmamalı?
12. `findTop3ByOrderBySalaryDesc()` H2 ile PostgreSQL'de neden farklı kişileri döner?

<details>
<summary>Cevaplar</summary>

1. 11 satır döner. Implicit yol INNER JOIN üretir, departmanı olmayan Kerem düşer.
2. `join` sadece filtreler. `join fetch` ilişkiyi aynı SQL'de doldurur ve N+1'i çözen odur.
3. Hibernate 6 kök entity'leri bellekte tekilleştirir. Veritabanı ise çalışan başına bir satır gönderir (LEFT JOIN ile 12, Hukuk dahil).
4. `NULL <> x` ifadesi `UNKNOWN` olur. Düzeltme: `or e.salary is null`.
5. Alt sorgu NULL içerir ve `x NOT IN (..., NULL)` hiçbir zaman `TRUE` olmaz. Düzeltmeler: alt sorguya `where x.manager is not null` eklemek ya da `not exists` kullanmak.
6. Eşleşmeyen satır NULL kolonlarla da olsa bir satırdır. `count(*)` onu sayar, `count(e)` NULL'u atlar.
7. Bulk sorgu persistence context'i atlar. `flushAutomatically = true` ve `clearAutomatically = true` bunu çözer.
8. Düz bulk update version'ı artırmaz, açık bir optimistic lock'u sessizce ezebilir. `versioned` version'ı artırır.
9. Satır limiti departman limiti olmadığı için Hibernate limiti SQL'e koymaz ve bellekte keser. Çözüm: ID'leri sayfala, sonra fetch et.
10. Sadece son sorguya (SQL: `union (select ... order by 1)`). Çözüm: birleşimi derived table'a sarmak.
11. `kolon < ?` koşulu NULL için `TRUE` olmaz. NULL'lı satırlar ya hiç gelmez ya da sonrası kaybolur.
12. NULL sıralaması farklı: PostgreSQL DESC'te NULL'ları başa, H2 sona koyar.
</details>
