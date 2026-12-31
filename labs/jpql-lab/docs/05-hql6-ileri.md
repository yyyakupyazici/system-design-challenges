# 05 · Hibernate 6 HQL: ileri sorgular

Kanıt: [`C05_AdvancedHqlTest`](../app/src/test/java/io/paramix/jpqllab/C05_AdvancedHqlTest.java) (12 test). Sorguların çoğu [`ReportQueries`](../app/src/main/java/io/paramix/jpqllab/query/ReportQueries.java) içinde.

Bu bölümdeki özellikler **standart JPQL'de yok**, Hibernate 6 HQL'e ait. Spring Boot 3 Hibernate 6 ile geldiği için `@Query` içinde de kullanılabilirler. Başka bir JPA sağlayıcısına (EclipseLink) geçersen çalışmazlar.

## 1. Window function

Satırları gruplamadan her satıra bir "pencere" üzerinden hesaplanan değer ekler:

```sql
select new io.paramix.jpqllab.dto.SalaryRank(
       concat(e.firstName, ' ', e.lastName),
       d.name,
       e.salary,
       dense_rank() over (partition by d.id order by e.salary desc),
       cast(avg(e.salary) over (partition by d.id) as BigDecimal))
from Employee e join e.department d
where e.salary is not null
```

| Fonksiyon | Ne verir |
|---|---|
| `row_number()` | 1, 2, 3, 4: eşitlikte de farklı numara |
| `rank()` | 1, 2, 2, 4: eşitlikte aynı, sonra atlar |
| `dense_rank()` | 1, 2, 2, 3: atlamaz |
| `lag(x)` / `lead(x)` | Önceki / sonraki satırın değeri |
| `sum(x) over (order by ... rows between unbounded preceding and current row)` | Kümülatif toplam |
| `avg(x) over (partition by ...)` | Grup ortalaması, satırları kaybetmeden |

Testler: `windowFunctions`, `lagAndRunningTotal`.

## 2. FROM içinde subquery (derived table): top-N per group

"Her departmanın en çok kazanan 2 kişisi" sorusunu `group by` ile çözemezsin. Window function'ın sonucunu da `WHERE` içinde kullanamazsın. Çözüm, sorguyu bir derived table'a sarmak:

```sql
select r.fullName as fullName, r.dept as dept, r.salary as salary
from (
    select concat(e.firstName, ' ', e.lastName) as fullName,
           e.department.name as dept,
           e.salary as salary,
           row_number() over (partition by e.department.id order by e.salary desc) as rn
    from Employee e
    where e.salary is not null and e.department is not null
) r
where r.rn <= :n
```

Test: `derivedTableTopN`.

## 3. CTE (WITH)

```sql
with projectHours as (
    select a.project.id as projectId, sum(a.hours) as total
    from Assignment a group by a.project.id
),
average as (
    select avg(x.total) as avgTotal from projectHours x
)
select p.code as code, ph.total as total
from Project p
join projectHours ph on ph.projectId = p.id
join average av on ph.total > av.avgTotal
```

CTE'lere `join` ile bağlanırken **alias zorunlu** (`join projectHours ph`). Lab'ı yazarken bulunan iki dialect ayrıntısı var:

* **Aynı HQL, farklı SQL:** PostgreSQL'de gerçek bir `with projecthours (...) as (...)` üretilir. H2'de Hibernate CTE'yi `FROM` içine derived table olarak gömer (`cte` testi iki durumu da doğruluyor).
* `ph.total > (select avg(x.total) from projectHours x)` biçimi H2 dialect'inde "Can't emulate lateral join" hatası veriyor. İkinci bir CTE (`average`) her iki veritabanında da çalışıyor.
* `value` H2'de rezerve kelime, alias olarak kullanılamıyor.

## 4. Recursive CTE: hiyerarşi

```sql
with chain as (
    select e.id as id, e.firstName as name, 0 as depth
    from Employee e where e.email = :email
    union all
    select r.id as id, r.firstName as name, c.depth + 1 as depth
    from Employee r join chain c on r.manager.id = c.id
)
select c.name as name, c.depth as depth from chain c order by c.depth, c.name
```

Ayşe'den başlayarak altındaki herkesi derinliğiyle listeler: Ayşe@0, Mehmet@1, Zeynep@1, Can@2 (`recursiveCte`). Organizasyon şemaları, kategori ağaçları ve malzeme listeleri için kullanılır.

## 5. UNION, INTERSECT, EXCEPT

```sql
select l.actorEmail from AuditLog l
except
select e.email from Employee e          -- giriş yapan ama çalışan olmayan: ghost@corp.io
```

`union` tekrarları atar, `union all` atmaz ve daha hızlıdır (`setOperations`).

### Tuzak: union sonrası ORDER BY

```sql
select ... from AuditLog l ...
union
select ... from Assignment a ...
order by 1
```

Bu yazımda `order by` **bütün sonuca değil, sadece son sorguya** bağlanır. Üretilen SQL `... union (select ... order by 1)` olur ve birleşik sonucun sırası **garanti değildir**. H2'de sonuç tesadüfen sıralı göründü, PostgreSQL'de `ghost@corp.io` başa geldi. Bu hata ancak test PostgreSQL'de çalıştırılınca ortaya çıktı (`orderByAfterUnionBindsToLastQuery`).

Çözüm: Birleşimi bir derived table'a sar, sıralamayı dışarıda yap.

```sql
select x.email from (
    select l.actorEmail as email from AuditLog l where l.action = 'LOGIN'
    union
    select a.employee.email as email from Assignment a where a.role = LEAD
) x
order by x.email
```

## 6. Polimorfizm

```sql
select e from Employee e         -- 12: 10 Employee + 2 Contractor (gerçek tipleriyle)
select c from Contractor c       -- 2: SQL'e "where emp_type = 'CONTRACTOR'" eklenir
select e.firstName, type(e) ...  -- her satırın sınıfı
```

Testler: `polymorphicQuery`, `selectType`.

## 7. Diğer HQL 6 kolaylıkları

| Özellik | Örnek |
|---|---|
| `\|\|` birleştirme | `e.firstName \|\| ' ' \|\| e.lastName` |
| `left`, `right`, `pad`, `repeat` | `left(e.lastName, 3)` |
| Tarih biçimlendirme | `format(e.hireDate as 'yyyy-MM')` |
| Tip dönüşümü | `cast(e.salary as Integer)` |
| Tarih aritmetiği | `e.hireDate + 5 year <= :today` |
| Sayfalama | `limit 10 offset 20`, `fetch first 1 rows only` |
| Kısa enum | `e.status = ACTIVE` |
| `insert ... select`, `update versioned` | bkz. [06](06-yazma-ve-persistence-context.md) |

Testler: `hqlConveniences`, `dateArithmetic`.

## 8. Taşınabilirlik sınırları

HQL veritabanından bağımsızdır, ama ancak **dialect'in desteklediği ölçüde**. `group by rollup(...)` PostgreSQL'de departman toplamlarına bir genel toplam satırı ekler. H2 dialect'inde ise Hibernate açık bir `UnsupportedOperationException: Summarization is not supported by DBMS` verir (`dialectLimits`). Taşınabilir alternatif `union all` kullanmak.

| Özellik | H2 2.3 | PostgreSQL 16 |
|---|---|---|
| Window function | ✅ | ✅ |
| CTE | ✅ (inline derived table olarak) | ✅ (gerçek `WITH`) |
| CTE üzerinde skaler subquery | ❌ | ✅ |
| Recursive CTE | ✅ | ✅ |
| `rollup` / `cube` | ❌ | ✅ |
| `PESSIMISTIC_WRITE` | `for update` | `for no key update` |
| `desc` sırasında NULL | sonda | **başta** |

Bu yüzden lab'daki testlerin tamamı **iki veritabanında da** çalıştırıldı (README → "PostgreSQL'de çalıştırmak").
