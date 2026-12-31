# 07 · Spring Data JPA ile JPQL

Kanıt: [`C07_SpringDataTest`](../app/src/test/java/io/paramix/jpqllab/C07_SpringDataTest.java) (14 test). Repository: [`EmployeeRepository`](../app/src/main/java/io/paramix/jpqllab/repository/EmployeeRepository.java).

Spring Data JPA, JPQL'in yerini almaz. JPQL'i **senin yerine yazar** ya da senin yazdığını çalıştırır.

## 1. Sorgu nereden gelir?

| Yol | Örnek | Ne zaman doğrulanır |
|---|---|---|
| Metot adından türetme | `findByDepartmentCodeAndStatusOrderBySalaryDesc` | Uygulama açılışında |
| `@Query` (JPQL) | `@Query("select e from Employee e join fetch ...")` | Uygulama açılışında |
| `@NamedQuery` (entity üzerinde) | `Employee.findHighEarners` ↔ `findHighEarners(...)` | EntityManagerFactory kurulurken |
| `@Query(nativeQuery = true)` | SQL | **Çalışma anında** |
| Specification / Criteria | `findAll(spec, sort)` | Çalışma anında (ama tip güvenli) |

Açılışta yapılan doğrulama büyük bir avantajdır: Yanlış yazılmış bir alan adı deploy'dan önce testte ya da açılışta yakalanır. Native query'de bu güvence yoktur.

## 2. Derived query anahtar kelimeleri

| Anahtar kelime | JPQL karşılığı |
|---|---|
| `findByEmail` | `where e.email = ?1` |
| `findByDepartmentCode` | `join e.department d where d.code = ?1` (iç içe özellik) |
| `...And... / ...Or...` | `and` / `or` |
| `Between`, `LessThan`, `GreaterThanEqual` | `between`, `<`, `>=` |
| `StartingWith`, `Containing`, `IgnoreCase` | `like ?%`, `like %?%`, `upper(...)` |
| `IsNull`, `IsNotNull`, `In`, `NotIn` | |
| `OrderBySalaryDesc` | `order by e.salary desc` |
| `findTop3By`, `findFirstBy` | `limit` |
| `countBy`, `existsBy`, `deleteBy` | `count`, `exists` (limit 1), silme |

Kural: Metot adı iki üç koşuldan uzunsa `@Query` yaz. `findByDepartmentCodeAndStatusAndSalaryGreaterThanAndHireDateAfterOrderBy...` gibi bir ad okunmaz.

## 3. Projection

```java
// Closed interface projection: SQL sadece first_name ve last_name seçer
List<EmployeeNameView> findByDepartmentCodeOrderByFirstName(String code);

// DTO: @Query + constructor expression
@Query("select new io.paramix.jpqllab.dto.EmployeeSummary(...) from Employee e join e.department d where ...")
List<EmployeeSummary> summariesEarningMoreThan(BigDecimal min);

// Dinamik: dönüş tipini çağıran seçer
<T> List<T> findByStatus(EmployeeStatus status, Class<T> type);
```

Testler: `interfaceProjection` (SQL'de `salary` yok), `dtoProjection`, `dynamicProjection`.

## 4. EntityGraph

```java
@EntityGraph(attributePaths = {"department", "manager"})
List<Employee> findBySalaryGreaterThanOrderBySalaryDesc(BigDecimal salary);
```

Türetilmiş sorguya `JOIN FETCH` eklemenin yolu budur. Tek SQL ile ilişkiler dolu gelir (`entityGraph`).

## 5. Sayfalama

```java
@Query(value = "select e from Employee e left join fetch e.department",
       countQuery = "select count(e) from Employee e")
Page<Employee> pageWithDepartment(Pageable pageable);
```

* `Page` iki SQL çalıştırır: veri sorgusu ve count sorgusu (`paging`). Toplam sayı gerekmiyorsa `Slice` ya da `Window` dön, count sorgusu çalışmaz.
* `countQuery`'yi ayrıca ver. Spring Data'nın türettiği count sorgusu fetch'leri ve gereksiz join'leri taşıyabilir.
* Koleksiyon fetch ile `Page` birlikte kullanılırsa sayfalama bellekte yapılır ([08](08-performans-ve-tuzaklar.md)).

### Keyset (seek) sayfalama

```java
Window<Employee> findFirst4ByOrderByHireDateDescIdAsc(ScrollPosition position);

Window<Employee> w = repo.findFirst4ByOrderByHireDateDescIdAsc(ScrollPosition.keyset());
while (w.hasNext()) w = repo.findFirst4ByOrderByHireDateDescIdAsc(w.positionAt(w.size() - 1));
```

`OFFSET 100000` veritabanının 100.000 satırı okuyup atması demektir. Keyset ise "son gördüğüm `(hire_date, id)` değerinden sonrasını" ister (`where hire_date < ? or (hire_date = ? and id > ?)`). Bu sorgu indeksi kullanır, derinlikten bağımsız olarak hızlıdır ve sayfalar arasında satır kaymaz (`keysetScrolling`: 3 pencere, SQL'de `offset` yok).

**Tuzak:** Sıralama kolonu NULL olabiliyorsa keyset koşulu (`salary < ?`) NULL satırlar için hiçbir zaman `TRUE` olmaz. H2'de NULL'lar sonda olduğu için Murat ve Gizem **hiç gelmez**. PostgreSQL'de başta oldukları için bu veri setinde kaybolmazlar, ama bir pencere NULL bir satırda biterse sonrası kaybolur (`keysetOnNullableColumn`). Keyset'i NULL olmayan ve sonunda tekil bir kolon (`id`) bulunan bir sıralama ile kullan.

## 6. NULL sıralaması ve Spring Data Sort

`findTop3ByOrderBySalaryDesc()` H2'de Ayşe, Elif, Mehmet döner. **PostgreSQL'de ise ilk ikisi maaşı NULL olan contractor'lar** olur (`topNAndNullOrdering`, iki veritabanında da doğrulandı). `Sort.Order.desc("salary").nullsLast()` ile ilgili iki önemli ayrıntı var:

* `findAll(Sort)` gibi Criteria tabanlı yollarda Hibernate 6.6 `UnsupportedOperationException: Applying Null Precedence using Criteria Queries is not yet supported` verir.
* `@Query` tabanlı sorguda Spring Data ifadeyi `order by`'a ekler. Hibernate de onu sadece gerektiğinde (PostgreSQL'de) SQL'e yazar.

En açık çözüm: `order by e.salary desc nulls last` ifadesini JPQL'in içine yazmak.

## 7. Specification: dinamik filtre

```java
public static Specification<Employee> salaryBetween(BigDecimal min, BigDecimal max) {
    if (min == null && max == null) return null;          // null = filtre yok
    return (root, query, cb) -> ...;
}

repo.findAll(Specification.allOf(inDepartment("IT"), salaryBetween(min, null), hasSkill("java"), nameContains(null)),
             Sort.by(DESC, "salary"));
```

Her filtre küçük, test edilebilir ve birleştirilebilir bir parçadır. `null` dönen parça yok sayılır. "En az bir aktif projesi olan" gibi koşullar `EXISTS` subquery ile yazılır ve satır çoğaltmaz (`specifications`, [`EmployeeSpecs`](../app/src/main/java/io/paramix/jpqllab/repository/EmployeeSpecs.java)).

## 8. Saf Criteria API

[`EmployeeSearchService`](../app/src/main/java/io/paramix/jpqllab/query/EmployeeSearchService.java) aynı aramayı Spring Data olmadan yapıyor. Veri ve count sorgusu için aynı predicate'ler iki ayrı `Root` üzerinde kurulur (`criteriaApiSearch`). Uç nokta: `GET /api/employees/search?dept=IT&skill=java&minSalary=80000&sort=salary,desc`.

Alan adlarını string olarak vermek (`root.get("salary")`) yazım hatasını çalışma anına bırakır. Tam tip güvenliği için `hibernate-processor` (JPA static metamodel, `Employee_.salary`) eklenebilir.

## 9. Native query

```java
@Query(value = "select e.first_name, e.last_name, e.salary from employees e where e.salary is not null order by e.salary desc limit :n",
       nativeQuery = true)
List<Object[]> topSalariesNative(int n);
```

Tablo ve kolon adlarıyla yazılır, veritabanına bağlıdır ve açılışta doğrulanmaz (`nativeQuery`). Recursive sorgular, JSONB operatörleri, full-text search ve veritabanına özel hint'ler için doğru araçtır. Diğer her şey için önce HQL'e bak: [05](05-hql6-ileri.md)'teki pek çok özellik (window, CTE, recursive CTE) artık native'e gerek bırakmıyor.
