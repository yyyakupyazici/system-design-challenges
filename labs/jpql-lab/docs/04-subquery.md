# 04 · Subquery

Kanıt: [`C04_SubqueryTest`](../app/src/test/java/io/paramix/jpqllab/C04_SubqueryTest.java) (9 test).

JPQL'de subquery standart olarak `WHERE` ve `HAVING` içinde kullanılabilir. HQL 6 bunu `SELECT` içine ve `FROM` içine (derived table, bkz. [05](05-hql6-ileri.md)) de genişletir.

## 1. Türler

| Tür | Örnek | Test |
|---|---|---|
| Skaler | `e.salary > (select avg(e2.salary) from Employee e2)` | `scalarSubquery` |
| Correlated | `... where e2.department = e.department`: dıştaki `e`'ye bağlı, her satır için ayrı değerlendirilir | `correlatedSubquery` |
| `in` | `e.department in (select p.department from Project p where ...)` | `inSubquery` |
| `exists` / `not exists` | `exists (select 1 from Assignment a where a.employee = e)` | `existsAndNotExists` |
| `all` / `any` (`some`) | `e.salary > all (select f.salary from ...)` | `allAndAny` |
| SELECT içinde | `select d.code, (select count(p) from Project p where p.department = d)` | `subqueryInSelect` |
| HAVING içinde | `having sum(e.salary) > (select ...)` | `subqueryInHaving` |

## 2. "En az bir" için JOIN değil EXISTS

```sql
-- Aktif projesi olan çalışanlar
select e from Employee e join e.assignments a where a.project.status = ACTIVE
select e from Employee e where exists (select 1 from Assignment a where a.employee = e and a.project.status = ACTIVE)
```

JOIN sürümünde veritabanı **8 satır** üretir, çünkü Ayşe ve Zeynep ikişer aktif projede. Entity seçtiğin için Hibernate 6 sonucu bellekte 6'ya indirir. Ama aynı sorguda `e.firstName` seçersen Ayşe iki kez gelir (`joinDuplicatesExistsDoesNot`). EXISTS hiçbir zaman satır çoğaltmaz ve ilk eşleşmede durabilir.

## 3. Tuzak: NOT IN ve NULL

"Yönetici olmayan çalışanlar":

```sql
select e from Employee e where e.id not in (select x.manager.id from Employee x)
```

Bu sorgu **hiç satır döndürmez**. Alt sorgunun sonucunda NULL'lar var, çünkü yöneticisi olmayanların `manager_id` değeri NULL. `x NOT IN (1, 2, NULL)` ifadesi `x <> 1 AND x <> 2 AND x <> NULL` demektir. Son terim `UNKNOWN` olduğu için ifade hiçbir zaman `TRUE` olmaz (`notInWithNull`).

İki doğru yol (ikisi de 8 satır):

```sql
... not in (select x.manager.id from Employee x where x.manager is not null)
... where not exists (select 1 from Employee x where x.manager = e)
```

**Kural:** Alt sorgu NULL üretebiliyorsa `not in` yerine `not exists` kullan.

## 4. Correlated subquery ve performans

Correlated subquery mantıksal olarak dıştaki her satır için yeniden çalışır. Modern optimizer'lar (PostgreSQL dahil) bunu genellikle join'e ya da semi-join'e çevirir. Yine de büyük tablolarda `EXPLAIN ANALYZE` ile planı kontrol et. Aynı sonucu window function ile tek geçişte hesaplamak da mümkün ([05](05-hql6-ileri.md) `salaryRanks`: departman ortalaması `avg(...) over (partition by ...)`).
