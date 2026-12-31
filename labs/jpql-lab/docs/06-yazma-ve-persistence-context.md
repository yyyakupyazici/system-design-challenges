# 06 · Yazma sorguları ve persistence context

Kanıt: [`C06_WritesAndPersistenceContextTest`](../app/src/test/java/io/paramix/jpqllab/C06_WritesAndPersistenceContextTest.java) (14 test).

JPQL'i doğru anlamak için sorgunun **persistence context** (first-level cache, `EntityManager`'ın içindeki "yönetilen nesneler haritası") ile ilişkisini bilmek gerekir. Hataların çoğu burada çıkar.

## 1. Auto flush

```java
Employee ayse = employee("ayse.yilmaz@corp.io");
ayse.setSalary(new BigDecimal("999"));      // sadece bellekte

em.createQuery("select e from Employee e where e.salary = 999", Employee.class).getResultList();
// SQL: 1) update employees set ... salary=999   2) select ...
```

`FlushModeType.AUTO` (varsayılan) ile Hibernate, sorgunun sonucunu etkileyecek yazılmamış değişiklik varsa sorgudan **önce** flush eder (`autoFlushBeforeQuery`).

Bu kontrol akıllı yapılır: Sorgu `Project` tablosuna bakıyorsa `Employee` değişikliği flush **edilmez**. Sonra `Employee` sorgulandığında edilir (`autoFlushOnlyWhenTablesOverlap`). Native query'lerde Hibernate hangi tablolara bakıldığını bilemez, bu yüzden davranış farklıdır. Gerekirse `addSynchronizedEntityClass` kullanılır.

## 2. Kimlik garantisi ve "persistence context kazanır"

* Aynı satır, aynı persistence context içinde **her zaman aynı Java nesnesidir**: `em.find`, bir JPQL sorgusu ve başka bir JPQL sorgusu aynı referansı döner (`identityGuarantee`).
* Bunun bir sonucu var: Entity sorgusu DB'den yeni değeri okusa bile, nesne zaten yönetiliyorsa **bellekteki nesneyi** döner, DB değerini üzerine yazmaz. Skaler sorgu (`select e.salary`) ise DB'deki değeri döner (`persistenceContextWins`).

```
bellekte: salary = 999 (flush edilmedi)
select e from Employee e ...        → 999     (yönetilen nesne)
select e.salary from Employee e ... → 120000  (DB)
```

## 3. Bulk UPDATE ve DELETE

```java
int n = em.createQuery("update Employee e set e.salary = e.salary * 1.10 where e.department.code = 'IT'")
          .executeUpdate();   // 5
```

Bulk işlemler doğrudan SQL'e çevrilir ve **persistence context'i atlar**:

| | Entity üzerinden (`setX` + flush) | Bulk JPQL |
|---|---|---|
| Kaç SQL | Satır başına bir UPDATE | Tek UPDATE |
| Bellekteki nesneler | Güncel | **Bayat kalır** |
| `@Version` | Artar | **Artmaz** (bkz. §5) |
| Cascade, `@PreUpdate` / `@PreRemove` | Çalışır | **Çalışmaz** |
| Etkilenen satır sayısı | | `executeUpdate()` döner |

`bulkUpdateBypassesPersistenceContext`: Güncellemeden sonra `ayse.getSalary()` hâlâ 120.000 döner. `em.refresh(ayse)` yapınca 132.000 olur. Murat da sayılır (5 satır). `NULL * 1.10` sonucu `NULL` kalır.

`bulkDelete`: Cascade çalışmaz. Çalışanı olan IT departmanını silmeye çalışınca FK kısıtı yüzünden veritabanı reddeder.

### Spring Data @Modifying

```java
@Modifying(flushAutomatically = true, clearAutomatically = true)
@Query("update Employee e set e.salary = e.salary * :factor where e.department.code = :code")
int raiseSalaries(String code, BigDecimal factor);
```

* `clearAutomatically`: İşlemden sonra persistence context'i boşaltır. Eski nesneler **detached** olur, bir sonraki okuma DB'den gelir (`modifyingClearsContext`).
* `flushAutomatically`: İşlemden önce bekleyen değişiklikleri yazar. Bu olmadan `clear` yazılmamış değişiklikleri **çöpe atar** (`modifyingFlushesFirst`: Zeynep'in bellekteki 100.000'i önce yazılır, sonuç 110.000 olur).

## 4. INSERT

JPA standardında JPQL INSERT yok, HQL'de var:

```sql
insert into AuditLog (actorEmail, action, createdAt)
select e.email, 'BONUS', :now from Employee e where e.salary > 100000

insert into AuditLog (actorEmail, action, createdAt) values ('ops@corp.io', 'MANUAL', :now)
```

Test: `insertStatements`.

## 5. @Version ve optimistic locking

```java
@Version private long version;
```

* Entity üzerinden güncelleme `update projects set ..., version=? where id=? and version=?` üretir ve version'ı artırır (`versionIncrementsOnDirtyUpdate`).
* Düz bulk `update Project p set ...` version'a **dokunmaz**. O sırada nesneyi düzenleyen bir kullanıcının değişikliği, araya giren bu güncellemeyi fark etmeden ezebilir.
* HQL'e özel `update versioned Project p set ...` version'ı da artırır (`updateVersioned`).
* Eski version'lı bir nesneyi `merge` etmek `OptimisticLockException` verir (`optimisticLockConflict`). REST'te bu durum genelde 409 Conflict'e çevrilir.

## 6. Pessimistic locking

```java
@Lock(LockModeType.PESSIMISTIC_WRITE)
@Query("select e from Employee e where e.email = :email")
Optional<Employee> lockByEmail(String email);
```

| Veritabanı | Üretilen |
|---|---|
| H2 | `select ... for update` |
| PostgreSQL | `select ... for no key update` |

PostgreSQL dialect'i daha hafif olan `for no key update` kilidini seçer. Bu kilit satırın güncellenmesini engeller, ama bu satıra FK ile bağlanan satırların eklenmesine izin verir (`pessimisticLock`). Kilit transaction sonuna kadar tutulur. Kilit bekleme süresi için `jakarta.persistence.lock.timeout` hint'i kullanılır.

## 7. Read-only sorgular

```java
@QueryHints(@QueryHint(name = HibernateHints.HINT_READ_ONLY, value = "true"))
```

Dönen entity'ler için snapshot tutulmaz ve dirty checking yapılmaz. Nesneyi değiştirsen bile UPDATE gitmez (`readOnlyHint`). Servis seviyesinde `@Transactional(readOnly = true)` Hibernate session'ını aynı moda alır.
