# 03 · Projection ve aggregation

Kanıt: [`C03_ProjectionAggregationTest`](../app/src/test/java/io/paramix/jpqllab/C03_ProjectionAggregationTest.java) (13 test).

## 1. Ne seçersen o gelir

| Seçim | Dönüş tipi | Persistence context'e girer mi? |
|---|---|---|
| `select e from Employee e` | `Employee` | **Evet**, yönetilir ve dirty checking yapılır |
| `select e.email from ...` | `String` | Hayır |
| `select e.firstName, e.salary from ...` | `Object[]` | Hayır |
| `... as name, ... as dept` + `Tuple.class` | `Tuple` (alias ile okunur) | Hayır |
| `select new paket.Dto(...)` | DTO / record | Hayır |
| `select new map(e.x as k, ...)` (HQL) | `Map<String, Object>` | Hayır |
| `select new list(...)` (HQL) | `List<Object>` | Hayır |

**Kural:** Sadece okuyup ekrana ya da API'ye göndereceğin veri için entity değil **DTO** seç. Daha az kolon okunur ve dirty checking maliyeti oluşmaz ([08](08-performans-ve-tuzaklar.md) `dtoReadsLess`).

## 2. Constructor expression

```java
public record EmployeeSummary(String fullName, String department, BigDecimal salary) {}
```
```sql
select new io.paramix.jpqllab.dto.EmployeeSummary(concat(e.firstName, ' ', e.lastName), d.name, e.salary)
from Employee e join e.department d
where e.salary > 90000
```

* Sınıf adı **tam nitelikli** olmalı (paket dahil).
* Parametre tipleri ve sırası constructor ile birebir eşleşmeli.
* Üretilen SQL sadece bu 3 değeri okur. `hire_date` ya da `email` seçilmez (`constructorExpression`).

## 3. Aggregate fonksiyonlar ve NULL

| Fonksiyon | Dönüş tipi | NULL ile davranışı |
|---|---|---|
| `count(e)` | `Long` | Satırları sayar |
| `count(e.salary)` | `Long` | NULL olmayanları sayar |
| `count(distinct x)` | `Long` | |
| `sum(BigDecimal alan)` | `BigDecimal` | NULL'ları atlar, **hiç satır yoksa NULL** döner |
| `sum(int alan)` | `Long` | |
| `avg(x)` | `Double` | NULL'ları atlar (paydaya girmez) |
| `min` / `max` | alanın tipi | |

Veri setinde 12 kişi var, ikisinin maaşı NULL:

```
count(e)                 = 12
count(e.salary)          = 10
sum(e.salary)            = 845.000
avg(e.salary)            = 84.500     ← 845.000 / 10
avg(coalesce(e.salary,0)) = 70.416,67 ← 845.000 / 12
```

Hangisi doğru, iş kuralına bağlı. Önemli olan farkın bilinçli seçilmesi (`aggregatesIgnoreNull`, `aggregateResultTypes`). Boş bir kümenin `sum()` sonucu `0` değil `NULL`'dur, `coalesce(sum(...), 0)` ile düzeltilir (`sumOfNothingIsNull`).

## 4. GROUP BY ve HAVING

```sql
select new io.paramix.jpqllab.dto.DepartmentStats(
       d.name, count(e), coalesce(sum(e.salary), 0), avg(e.salary), max(e.salary))
from Department d
left join d.employees e
group by d.name
having count(e) >= :min
order by count(e) desc, d.name
```

* `WHERE` gruplamadan **önce** satırları, `HAVING` gruplamadan **sonra** grupları filtreler.
* LEFT JOIN sayesinde çalışanı olmayan Hukuk departmanı `0` ile gelir (`groupByHaving`).

### Tuzak: LEFT JOIN ile count(*)

```sql
select d.code, count(*), count(e) from Department d left join d.employees e where d.code = 'LEG' group by d.code
-- LEG, 1, 0
```

Çalışanı olmayan departman da LEFT JOIN'de bir satır (çalışan kolonları NULL) üretir. `count(*)` bu satırı **1** sayar, `count(e)` NULL'u atladığı için **0** sayar (`countStarWithLeftJoin`).

## 5. CASE ile pivot (koşullu aggregation)

```sql
select d.code,
       sum(case when p.status = ACTIVE then 1 else 0 end),
       sum(case when p.status = COMPLETED then 1 else 0 end),
       sum(case when p.status in (PLANNED, ON_HOLD) then 1 else 0 end)
from Department d left join d.projects p
group by d.code
```

Tek sorguda departman başına proje durumlarını sütunlara açar (`pivotWithCase`, [`ReportQueries.projectStatusPivot`](../app/src/main/java/io/paramix/jpqllab/query/ReportQueries.java)).

## 6. DISTINCT

`select distinct e.address.city from Employee e` tekrar eden değerleri atar. Sıralamaya dikkat: `İstanbul` ve `İzmir`, `Kocaeli`'den sonra gelir, çünkü H2'de ve `C.UTF-8` collation'lı bu PostgreSQL kurulumunda karşılaştırma Unicode kod noktasına göre yapılır (`İ` = U+0130). Sonuç veritabanının collation ayarına bağlıdır. Türkçe sıralama gerekiyorsa `tr-TR-x-icu` gibi bir collation kullanmak gerekir.
