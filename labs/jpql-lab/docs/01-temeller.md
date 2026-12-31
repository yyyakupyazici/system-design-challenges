# 01 · JPQL temelleri

Bu belgedeki her davranış [`C01_BasicsTest`](../app/src/test/java/io/paramix/jpqllab/C01_BasicsTest.java) ile kanıtlı (18 test). Veri seti: [`SampleData`](../app/src/main/java/io/paramix/jpqllab/data/SampleData.java).

## 1. JPQL nedir, SQL'den farkı ne?

**JPQL (Jakarta Persistence Query Language)**, JPA'nın sorgu dilidir. Yazımı SQL'e benzer ama **tablolar ve kolonlar üzerinde değil, entity sınıfları ve alanları üzerinde** çalışır. Veritabanı JPQL'i hiç görmez. JPA sağlayıcısı (burada Hibernate 6.6) onu o anki veritabanının SQL'ine çevirir.

**HQL (Hibernate Query Language)** ise JPQL'in üst kümesidir. Her JPQL sorgusu geçerli bir HQL sorgusudur. HQL 6'nın window function, CTE ve `limit` gibi ek özelliklerini [05](05-hql6-ileri.md)'te göreceksin.

```java
@Entity @Table(name = "employees")
public class Employee {
    @Column(name = "first_name") String firstName;
    @ManyToOne @JoinColumn(name = "department_id") Department department;
}
```

| | Yazdığın (JPQL) | Giden (SQL) |
|---|---|---|
| Kaynak | `from Employee e` | `from employees e1_0` |
| Alan | `e.firstName` | `e1_0.first_name` |
| İlişki | `e.department.code` | `join departments d1_0 on d1_0.id = e1_0.department_id ... d1_0.dept_code` |

Testte: `entityNamesNotTableNames`, `generatedSqlUsesMapping`. `from employees` yazmak `IllegalArgumentException` verir. Yanlış alan adı (`e.salry`) da sorgu **daha veritabanına gitmeden** yakalanır, çünkü Hibernate sorguyu entity metamodel'ine karşı doğrular.

## 2. Bir JPQL sorgusunun yolculuğu

```mermaid
flowchart LR
  A[JPQL string] --> B[ANTLR parse<br/>→ SQM ağacı]
  B --> C[Semantik analiz<br/>entity / alan / tip var mı?]
  C --> D[Query plan cache]
  D --> E[Auto flush<br/>gerekiyorsa]
  E --> F[SQL üretimi<br/>Dialect: H2 / PostgreSQL]
  F --> G[JDBC PreparedStatement<br/>parametreler bağlanır]
  G --> H[ResultSet → entity / DTO<br/>persistence context]
```

1. **Parse:** Sorgu metni ANTLR ile ayrıştırılır ve SQM (Semantic Query Model) ağacı oluşur.
2. **Semantik analiz:** `Employee` diye bir entity, `salary` diye bir alan var mı, tipler uyuşuyor mu kontrol edilir.
3. **Plan cache:** Aynı JPQL ikinci kez parse edilmez ([08](08-performans-ve-tuzaklar.md), `queryPlanCache`).
4. **Auto flush:** Bellekte yazılmamış değişiklik sorgunun sonucunu etkiliyorsa önce `UPDATE` gider ([06](06-yazma-ve-persistence-context.md)).
5. **SQL üretimi:** `@Table`, `@Column` ve `@JoinColumn` mapping'leri ile **Dialect** kullanılır. Aynı JPQL H2'de ve PostgreSQL'de farklı SQL'e dönüşebilir.
6. **JDBC:** Parametreler `?` olarak bağlanır.
7. **Sonuç eşleme:** Satırlar entity'ye dönüşür. Entity persistence context'te zaten varsa **yeni nesne oluşturulmaz**, aynı nesne döner.

Üretilen SQL'i görmek için `application.yml`'de `logging.level.org.hibernate.SQL: debug` açık. Testler SQL'i [`SqlCapture`](../app/src/main/java/io/paramix/jpqllab/support/SqlCapture.java) (bir Hibernate `StatementInspector`) ile yakalayıp doğruluyor.

## 3. SELECT ve FROM

```sql
select e from Employee e                         -- entity
select e.firstName, e.salary from Employee e     -- kolonlar (Object[])
from Employee e where e.salary > 100000           -- HQL: select yazmak şart değil
```

`select e from Employee e` 12 satır döner, çünkü sorgu **polimorfiktir**: alt sınıf `Contractor` da gelir ([05](05-hql6-ileri.md)).

## 4. Parametreler

| Tür | Yazım | Bağlama |
|---|---|---|
| Named | `where e.status = :status` | `.setParameter("status", ACTIVE)` |
| Positional | `where e.lastName = ?1` | `.setParameter(1, "Kaya")` |
| Koleksiyon | `where e.status in :statuses` | `.setParameter("statuses", List.of(...))` |

Değer SQL metnine **yazılmaz**, `?` olarak bağlanır (`namedAndPositionalParameters`).

### SQL injection

```java
// YANLIŞ
em.createQuery("select e from Employee e where e.lastName = '" + input + "'")
```

`input = "x' or '1'='1"` olduğunda filtre delinir ve 12 kişinin hepsi döner. Parametre bağlandığında aynı girdi 0 satır döndürür (`stringConcatenationIsInjection`). Dinamik sorgu gerekiyorsa string birleştirme yerine Criteria API ya da Specification kullan ([07](07-spring-data-jpa.md)).

## 5. WHERE operatörleri

| Operatör | Örnek | Not |
|---|---|---|
| `=`, `<>`, `<`, `>=` | `e.salary >= 100000` | |
| `between` | `e.salary between 70000 and 90000` | Uçlar **dahil** |
| `in` | `e.status in (ON_LEAVE, TERMINATED)` | Parametre olarak liste alır |
| `like` | `e.lastName like 'Y%'` | `%` sıfır ya da çok karakter, `_` tek karakter |
| `is null` | `e.department is null` | `= null` **çalışmaz** |
| `is empty` | `e.skills is empty` | Koleksiyon boş mu |
| `size()` | `size(e.assignments) >= 2` | Koleksiyon boyutu (alt sorguya dönüşür) |
| `member of` | `'java' member of e.skills` | Koleksiyonda var mı |
| `and` / `or` / `not` | | |

### NULL üç değerli mantıktır

Veri setinde 12 kişi var ve sadece Ayşe 120.000 alıyor. `where e.salary <> 120000` 11 değil **9** satır döner, çünkü maaşı `NULL` olan iki contractor'da `NULL <> 120000` ifadesi `TRUE` değil `UNKNOWN` olur. Doğrusu `... or e.salary is null` (`nullSemantics`).

## 6. Embedded ve enum

* `e.address.city`: `@Embeddable Address` aynı tablonun kolonlarıdır, **join oluşmaz** (`embeddedPath`).
* Enum'u parametreyle, tam nitelikli adla (`io.paramix...EmployeeStatus.ON_LEAVE`) ya da HQL 6'da **kısa adla** (`e.status = ON_LEAVE`) yazabilirsin. `@Enumerated(STRING)` olduğu için SQL'de `'ON_LEAVE'` metni karşılaştırılır (`enumLiterals`). `ORDINAL` kullanma: enum sırası değişirse veri bozulur.

## 7. Fonksiyonlar

| Grup | Fonksiyonlar |
|---|---|
| String | `concat`, `upper`, `lower`, `trim`, `length`, `substring(s, başlangıç, uzunluk)`, `locate(aranan, s)` |
| Sayı | `abs`, `sqrt`, `mod`, `round`, `+ - * /` |
| Tarih | `current_date`, `current_timestamp`, `year()`, `month()`, `extract(month from d)` |
| Koşul | `case when ... then ... else ... end`, `coalesce(a, b)`, `nullif(a, b)` |

`substring` 1'den başlar. `nullif(x, 0)` sıfıra bölmeyi önlemenin klasik yoludur (`caseCoalesceNullif`).

## 8. ORDER BY ve NULL sırası

```sql
order by e.salary desc nulls last, e.lastName
```

NULL'ların nereye sıralanacağı **veritabanına göre değişir**:

| | `asc` | `desc` |
|---|---|---|
| PostgreSQL (NULL en büyük) | NULL'lar sonda | NULL'lar **başta** |
| H2 (NULL en küçük) | NULL'lar başta | NULL'lar sonda |

`nulls first` ve `nulls last` bu farkı ortadan kaldırır. Hibernate, istediğin sıra veritabanının varsayılanıyla zaten aynıysa ifadeyi SQL'e hiç yazmaz. Bu yüzden H2'de `desc nulls last` SQL'de `desc` olarak görünür (`orderBy`, iki veritabanında da doğrulandı).

## 9. Sayfalama

```java
query.setFirstResult(20).setMaxResults(10);            // JPA standardı
"... order by e.salary desc limit 10 offset 20"         // HQL 6
"... fetch first 10 rows only"                          // HQL 6
```

Sayfalamada `order by` olmazsa sayfalar arasında satır kayabilir. Büyük offset'ler yavaştır, keyset sayfalama için [07](07-spring-data-jpa.md)'ye bak.

## 10. Sonuç almak

| Metot | Sonuç yoksa | Birden fazlaysa |
|---|---|---|
| `getResultList()` | boş liste | liste |
| `getSingleResult()` | `NoResultException` | `NonUniqueResultException` |
| `getResultStream().findFirst()` | `Optional.empty()` | ilki |
| Spring Data `Optional<T> findBy...` | `Optional.empty()` | `IncorrectResultSizeDataAccessException` |

**TypedQuery** (`createQuery(jpql, Employee.class)`) tip kontrolü yapar. Hibernate 6.6'da bu kontrolün **ne zaman** yapıldığı uyuşmazlığın türüne bağlı (`typedQueryChecksResultType`):

* Entity uyuşmazlığı (`select d from Department d` sorgusundan `Employee` istemek) sorgu **oluşturulurken** `QueryTypeMismatchException` verir.
* Skaler uyuşmazlık (`select e.firstName` sorgusundan `Long` istemek) Hibernate tarafından "Long'u bu değerden kur" diye yorumlanır ve **çalıştırılırken** `InstantiationException` verir.
