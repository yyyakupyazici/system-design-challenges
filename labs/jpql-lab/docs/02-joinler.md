# 02 · Join'ler

Kanıt: [`C02_JoinTest`](../app/src/test/java/io/paramix/jpqllab/C02_JoinTest.java) (17 test).

## 1. JPQL'de join ilişki üzerinden yapılır

SQL'de `join departments d on d.id = e.department_id` yazarsın. JPQL'de ise **ilişki alanını** kullanırsın, `on` koşulunu Hibernate mapping'den kendisi çıkarır:

```sql
select e from Employee e join e.department d where d.code = 'IT'
```

## 2. Join türleri

| Yazım | Ne yapar | Ne zaman |
|---|---|---|
| `e.department.name` (implicit) | **INNER** join | Kısa filtreler. Nullable ilişkide dikkat |
| `join e.department d` | INNER join | Filtrelemek için |
| `left join e.department d` | LEFT OUTER join | Eşleşmeyenleri de görmek için |
| `join fetch e.department` | Join + ilişkiyi **doldur** | N+1'i önlemek için |
| `left join d.projects p on p.status = ACTIVE` | Join'e ek koşul | LEFT JOIN'i bozmadan filtrelemek için |
| `join AuditLog l on l.actorEmail = e.email` | Entity join (mapping yok) | İlişkisiz tablolar |
| `from Employee e, Department d where ...` | Theta / cross join | Eşitlik dışı koşullar |
| `join e.skills s` | ElementCollection join | Değer koleksiyonları |

## 3. Implicit join'in sinsi INNER'ı

```sql
select e.firstName, e.department.name from Employee e     -- 11 satır
select e.firstName, d.name from Employee e left join e.department d   -- 12 satır
```

Kerem'in departmanı yok. Implicit yol ifadesi INNER JOIN ürettiği için Kerem **hata vermeden kaybolur** (`implicitJoinIsInner`). Nullable bir ilişkide nokta ile gezinirken bunu hatırla.

İstisna: `e.department.id` join üretmez. FK zaten `employees.department_id` kolonundadır, Hibernate doğrudan onu kullanır (`foreignKeyAccessNeedsNoJoin`).

## 4. JOIN ve JOIN FETCH farkı

```java
// 1) Sade join: filtreler ama departmanı YÜKLEMEZ, ilişki hâlâ lazy proxy
select e from Employee e join e.department d where d.code = 'FIN'

// 2) Fetch join: departman aynı SQL'de seçilir ve entity'nin içine doldurulur
select e from Employee e join fetch e.department
```

| | SQL sayısı (11 çalışan, 3 farklı departman) |
|---|---|
| Lazy + döngüde `getDepartment().getName()` | 1 + 3 = **4** (N+1) |
| `join fetch e.department` | **1** |

N+1'in "N"i satır sayısı değil, **farklı** ilişkili entity sayısıdır, çünkü persistence context aynı departmanı ikinci kez yüklemez (`nPlusOne`, `joinFetchSolvesNPlusOne`, `plainJoinDoesNotFetch`).

## 5. Koleksiyon fetch ve tekilleştirme

```sql
select d from Department d left join fetch d.employees
```

SQL her çalışan için bir satır döner ve IT 5 kez tekrar eder. **Hibernate 6** kök entity'leri kendisi tekilleştirir. Hibernate 5'te `distinct` yazmak gerekiyordu, artık gerekmiyor (`collectionFetchDeduplicates`).

Dikkat: Bu tekilleştirme **bellekte** yapılır. Veritabanı yine de çoğaltılmış satırları üretir ve gönderir ([04](04-subquery.md) `joinDuplicatesExistsDoesNot`, [08](08-performans-ve-tuzaklar.md) `cartesianProduct`).

## 6. ON ile WHERE farkı

```sql
-- ON: koşul join'e ait, sol taraf korunur → 5 satır (LEG ve MKT null projeyle gelir)
from Department d left join d.projects p on p.status = ACTIVE

-- WHERE: join'den sonra filtreler → 3 satır (LEG ve MKT düşer, LEFT JOIN anlamını yitirir)
from Department d left join d.projects p where p.status = ACTIVE
```

Test: `joinOnVersusWhere`.

## 7. Tuzak: fetch edilen koleksiyonu filtrelemek

```sql
select d from Department d join fetch d.projects p where d.code = 'IT' and p.status = ACTIVE
```

IT'nin 3 projesi var. Dönen `Department` nesnesinin `getProjects()` listesinde ise **2** proje bulunur (`filteringAFetchedCollectionCorruptsIt`). Entity "IT'nin projeleri bunlar" diyerek eksik bir gerçeği taşır. Bu nesne aynı persistence context'te başka bir yerde kullanılırsa ya da cascade ile kaydedilirse hata oluşur.

Kural: **fetch join'in alias'ını WHERE'de kullanma.** Filtre gerekiyorsa projeleri ayrı sorgula ya da DTO döndür.

## 8. Self join ve çok adımlı join

```sql
select e.firstName from Employee e join e.manager m where m.firstName = 'Ayşe'

select distinct e.firstName
from Employee e join e.assignments a join a.project p
where p.department.code = 'FIN'
```

Testler: `selfJoin`, `multiHopJoin`.

## 9. İlişkisi olmayan entity'leri birleştirmek

`AuditLog` ile `Employee` arasında mapping yok, ikisi sadece e-posta üzerinden eşleşiyor:

```sql
select l.action, e.firstName
from AuditLog l left join Employee e on e.email = l.actorEmail
```

`ghost@corp.io` kaydı çalışan olmadığı için `null` ile gelir (`entityJoinWithoutMapping`). Theta join (`from Employee e, Department d where e.address.city = d.location.city`) de geçerlidir. Ama koşulu unutursan kartezyen çarpım oluşur (`thetaJoin`: 15 satır).

## 10. MultipleBagFetchException

`Department.employees` ve `Department.projects` ikisi de `List`'tir. Sırasız ve tekrar edebilen bu koleksiyonlara Hibernate "bag" der. İkisini aynı sorguda fetch etmek:

```sql
select d from Department d left join fetch d.employees left join fetch d.projects
```

`MultipleBagFetchException` verir (`multipleBagFetch`). Hibernate bunu reddediyor, çünkü 5 çalışan × 3 proje satırından hangi tekrarın gerçek olduğunu bilemez.

**Çözüm:** Koleksiyonları iki ayrı sorguda fetch et. Persistence context iki sonucu aynı `Department` nesnelerinde birleştirir. Toplam 2 SQL olur ve kartezyen çarpım oluşmaz (`fetchCollectionsInSeparateQueries`):

```java
List<Department> depts = em.createQuery("select d from Department d left join fetch d.employees", Department.class).getResultList();
em.createQuery("select d from Department d left join fetch d.projects where d in :depts", Department.class)
  .setParameter("depts", depts).getResultList();
```

Alternatifler: Koleksiyonu `Set` yapmak hatayı susturur ama kartezyen çarpımı **gizler**. Batch fetching de bir seçenek ([08](08-performans-ve-tuzaklar.md)).

## 11. Kalıtım: TREAT ve TYPE

```sql
select e.firstName from Employee e where treat(e as Contractor).hourlyRate > 800
select count(e) from Employee e where type(e) = Employee       -- 10: contractor'lar hariç
```

`SINGLE_TABLE` kalıtımda `type(e)`, `emp_type` discriminator kolonuna çevrilir (`treatAndType`).
