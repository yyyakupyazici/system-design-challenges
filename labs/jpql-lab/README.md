# JPQL Lab

**JPQL ve Hibernate 6 HQL, A'dan Z'ye, testlerle kanıtlanarak:** entity ile tablo farkı, parametreler ve operatörler, join türleri ve N+1, projection ve aggregation, subquery'ler, window function, CTE ve recursive CTE, bulk yazma ile persistence context ilişkisi, kilitler, Spring Data JPA'nın sorgu yolları ve performans tuzakları.

> Bu bir challenge değil, bir laboratuvar. Tek bir küçük şirket veri modeli (departman, çalışan, proje, atama, denetim kaydı) üzerinde **112 test** var. Her test bir JPQL kuralını gerçek sorgu, üretilen SQL ve atılan SQL sayısıyla gösteriyor. Testlerin tamamı hem **H2** hem **PostgreSQL 16** üzerinde çalıştırıldı. İki veritabanı arasındaki farklar da testlerde belgelendi.

---

## Nasıl okunmalı?

| # | Belge | Konu | Test |
|---|---|---|---|
| 1 | [01-temeller](docs/01-temeller.md) | JPQL nedir, sorgunun yolculuğu, SELECT/WHERE, parametreler, SQL injection, NULL mantığı, koleksiyon operatörleri, fonksiyonlar, NULL sıralaması, sayfalama, TypedQuery | [`C01_BasicsTest`](app/src/test/java/io/paramix/jpqllab/C01_BasicsTest.java) (18) |
| 2 | [02-joinler](docs/02-joinler.md) | Implicit / inner / left / fetch / ON / entity / theta join, N+1, koleksiyon fetch, fetch + WHERE tuzağı, MultipleBagFetchException, TREAT/TYPE | [`C02_JoinTest`](app/src/test/java/io/paramix/jpqllab/C02_JoinTest.java) (17) |
| 3 | [03-projeksiyon-ve-gruplama](docs/03-projeksiyon-ve-gruplama.md) | Object[], Tuple, DTO, `new map`, aggregate'ler ve NULL, GROUP BY / HAVING, `count(*)` tuzağı, CASE ile pivot | [`C03_ProjectionAggregationTest`](app/src/test/java/io/paramix/jpqllab/C03_ProjectionAggregationTest.java) (13) |
| 4 | [04-subquery](docs/04-subquery.md) | Skaler, correlated, IN, EXISTS, ALL/ANY, SELECT ve HAVING içinde subquery, **NOT IN + NULL** | [`C04_SubqueryTest`](app/src/test/java/io/paramix/jpqllab/C04_SubqueryTest.java) (9) |
| 5 | [05-hql6-ileri](docs/05-hql6-ileri.md) | Window function, derived table ile top-N, CTE, recursive CTE, UNION/INTERSECT/EXCEPT, **union + order by tuzağı**, polimorfizm, dialect sınırları | [`C05_AdvancedHqlTest`](app/src/test/java/io/paramix/jpqllab/C05_AdvancedHqlTest.java) (12) |
| 6 | [06-yazma-ve-persistence-context](docs/06-yazma-ve-persistence-context.md) | Auto flush, kimlik garantisi, bulk UPDATE/DELETE/INSERT, `@Modifying`, `@Version`, `update versioned`, pessimistic lock, read-only | [`C06_WritesAndPersistenceContextTest`](app/src/test/java/io/paramix/jpqllab/C06_WritesAndPersistenceContextTest.java) (14) |
| 7 | [07-spring-data-jpa](docs/07-spring-data-jpa.md) | Derived query, `@Query`, `@NamedQuery`, projection'lar, EntityGraph, Page, keyset (Window), NULL sıralaması, Specification, Criteria API, native | [`C07_SpringDataTest`](app/src/test/java/io/paramix/jpqllab/C07_SpringDataTest.java) (14) |
| 8 | [08-performans-ve-tuzaklar](docs/08-performans-ve-tuzaklar.md) | N+1'in üç çözümü, koleksiyon fetch + sayfalama, iki adımlı sayfalama, kartezyen çarpım, IN padding, plan cache, kontrol listesi, **12 soruluk kendini test et** | [`C08_PerformanceTest`](app/src/test/java/io/paramix/jpqllab/C08_PerformanceTest.java) (10) |
| – | Uygulama | Playground, rapor ve arama uç noktaları uçtan uca | [`PlaygroundControllerTest`](app/src/test/java/io/paramix/jpqllab/web/PlaygroundControllerTest.java) (5) |

Diyagramlar: [`design/domain.mmd`](design/domain.mmd) (veri modeli), [`design/query-lifecycle.mmd`](design/query-lifecycle.mmd) (bir sorgunun persistence context ile yolculuğu).

## Veri modeli

```
Department ──< Employee >── manager (self)        Employee ──< Assignment >── Project
     │            │  └─ skills (@ElementCollection)                              │
     └──< Project │  └─ address (@Embedded)                     Department ──< ──┘
                  └─ Contractor (SINGLE_TABLE kalıtım)          AuditLog (mapping yok, e-posta ile)
```

[`SampleData`](app/src/main/java/io/paramix/jpqllab/data/SampleData.java) içindeki kenar durumlar **bilerek konuldu**: çalışanı olmayan departman (Hukuk), departmanı olmayan çalışan (Kerem), maaşı NULL olan contractor'lar, skill'i olmayan çalışan, çalışan olmayan bir denetim kaydı (`ghost@corp.io`). JPQL hatalarının çoğu tam bu kenarlarda ortaya çıkar.

### Akılda kalacak tek cümleler

1. **JPQL entity'lerle konuşur**, SQL'i Hibernate yazar. Ne yazdığını bilmek için üretilen SQL'e bak.
2. **Nokta ile gezinmek** (`e.department.name`) INNER JOIN'dir. Nullable ilişkide satırlar sessizce kaybolur.
3. **`join` filtreler, `join fetch` yükler.** N+1'i çözen ikincisi ya da batch fetching'dir.
4. **Fetch join alias'ını WHERE'de kullanma.** Entity'nin koleksiyonu eksik dolar.
5. **NULL üç değerli mantıktır:** `<>`, `NOT IN`, `count(*)`, `avg`, keyset sayfalama ve `ORDER BY` bunu ayrı ayrı hissettirir.
6. **"En az bir" için EXISTS kullan.** JOIN satır çoğaltır.
7. **Bulk UPDATE/DELETE persistence context'i, cascade'i ve `@Version`'ı atlar.** Bunun için `@Modifying(flushAutomatically, clearAutomatically)` ve `update versioned` var.
8. **Koleksiyon fetch ile sayfalama bellekte yapılır.** Önce ID'leri sayfala, sonra fetch et.
9. **`union ... order by` sadece son sorguyu sıralar.** Birleşimi derived table'a sar.
10. **H2'de geçen test PostgreSQL'de geçmeyebilir.** NULL sırası, kilit türü ve CTE üretimi farklı. Kritik sorguları gerçek veritabanında test et.

## Hızlı başlangıç

Java 21 ve Maven yeterli. Docker gerekmez, testler bellek içi H2 ile çalışır.

```bash
cd app && mvn test
```

```bash
cd app && mvn spring-boot:run
```

Uygulama açılırken örnek veriyi yükler. H2 konsolu: `http://localhost:8080/h2-console` (JDBC URL: `jdbc:h2:mem:jpqllab`).

### JPQL playground

Yazdığın JPQL'i çalıştırır, sonucu ve **Hibernate'in ürettiği SQL'i** birlikte döner. Sadece okuma sorgularına izin verir, her çağrı rollback edilir.

```bash
curl -s -X POST localhost:8080/api/jpql -H 'Content-Type: application/json' \
  -d '{"query":"select d.name, count(e) from Department d left join d.employees e group by d.name order by count(e) desc"}'
```

```json
{"jpql":"select d.name, count(e) from Department d left join d.employees e group by d.name order by count(e) desc",
 "sql":["select d1_0.dept_name,count(e1_0.id) from departments d1_0 left join employees e1_0 on d1_0.id=e1_0.department_id group by d1_0.dept_name order by count(e1_0.id) desc fetch first ? rows only"],
 "rowCount":4,
 "rows":[["Bilgi Teknolojileri",5],["Finans",3],["Pazarlama",3],["Hukuk",0]],
 "elapsedMicros":28900}
```

Parametreli sorgu:

```bash
curl -s -X POST localhost:8080/api/jpql -H 'Content-Type: application/json' \
  -d '{"query":"select e.firstName, e.salary from Employee e where e.salary > :min", "params":{"min":100000}}'
```

Denemek için hazır sorgular:

```bash
curl -s localhost:8080/api/jpql/examples
```

### Rapor ve arama uç noktaları

| Uç nokta | Sorgu tekniği |
|---|---|
| `GET /api/reports/departments?minHeadcount=3` | LEFT JOIN + GROUP BY + HAVING + DTO |
| `GET /api/reports/salary-ranks` | Window function (`dense_rank`, `avg over`) |
| `GET /api/reports/top-earners?n=2` | Derived table + `row_number` |
| `GET /api/reports/org-chart?managerEmail=ayse.yilmaz@corp.io` | Recursive CTE |
| `GET /api/employees/search?dept=IT&skill=java&minSalary=80000&onActiveProject=true&sort=salary,desc` | Criteria API + EXISTS + sayfalama |

```bash
curl -s 'localhost:8080/api/reports/top-earners?n=1'
```

```json
[{"fullName":"Ayşe Yılmaz","dept":"Bilgi Teknolojileri","salary":120000.00},
 {"fullName":"Elif Şahin","dept":"Finans","salary":110000.00},
 {"fullName":"Deniz Aydın","dept":"Pazarlama","salary":90000.00}]
```

## PostgreSQL'de çalıştırmak

```bash
docker compose up -d
```

```bash
cd app && mvn test -Dspring.profiles.active=postgres
```

```bash
cd app && mvn spring-boot:run -Dspring-boot.run.profiles=postgres
```

`postgres` profili `localhost:5432/jpqllab` (kullanıcı ve şifre: `lab`) adresine bağlanır. JPA testleri `@AutoConfigureTestDatabase(replace = NONE)` ile profilin veritabanını kullanır. Testler verilerini kendi transaction'larında yükleyip rollback ettiği için veritabanında bir şey kalmaz.

İki veritabanında da çalıştırılınca ortaya çıkan farklar (hepsi testlerde `isPostgres()` dalıyla belgelendi):

| Konu | H2 2.3 | PostgreSQL 16 | Test |
|---|---|---|---|
| `desc` sıralamasında NULL | sonda | **başta** | `C01.orderBy`, `C07.topNAndNullOrdering` |
| `union ... order by 1` | tesadüfen sıralı görünür | sıralama bozuk | `C05.orderByAfterUnionBindsToLastQuery` |
| CTE'nin SQL'i | inline derived table | gerçek `with` | `C05.cte` |
| `group by rollup` | Hibernate reddeder | çalışır | `C05.dialectLimits` |
| `PESSIMISTIC_WRITE` | `for update` | `for no key update` | `C06.pessimisticLock` |
| NULL'lı kolonda keyset | NULL satırlar kaybolur | bu veride kaybolmaz, ama güvenli değil | `C07.keysetOnNullableColumn` |

## Klasör yapısı

```
labs/jpql-lab/
  README.md
  docker-compose.yml          # PostgreSQL 16
  design/                     # Mermaid: veri modeli, sorgu yaşam döngüsü
  docs/01..08-*.md            # bölüm bölüm anlatım
  app/
    src/main/java/io/paramix/jpqllab/
      domain/                 # Department, Employee, Contractor, Project, Assignment, AuditLog, Address
      repository/             # Spring Data: derived, @Query, named, projection, EntityGraph, Window, @Modifying, @Lock, Specs
      query/                  # ReportQueries (HQL 6: window, CTE, recursive, union), EmployeeSearchService (Criteria API)
      web/                    # JPQL playground, rapor ve arama uç noktaları
      support/SqlCapture      # Hibernate StatementInspector: üretilen her SQL'i yakalar
      data/                   # örnek veri ve yükleyici
    src/test/java/io/paramix/jpqllab/
      JpqlTestBase            # @DataJpaTest, her testten önce veri + temiz sayaç
      C01..C08_*Test          # bölüm testleri
      web/                    # uçtan uca MockMvc testleri
```

## Sürümler

Spring Boot 3.5.6, Hibernate ORM 6.6.29, Java 21, H2 2.3.232, PostgreSQL 16.
