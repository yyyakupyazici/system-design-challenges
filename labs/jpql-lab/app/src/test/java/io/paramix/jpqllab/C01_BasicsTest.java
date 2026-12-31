package io.paramix.jpqllab;

import io.paramix.jpqllab.domain.Employee;
import io.paramix.jpqllab.domain.EmployeeStatus;
import jakarta.persistence.NoResultException;
import jakarta.persistence.NonUniqueResultException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.*;

/** Bölüm 1 · docs/01-temeller.md: SELECT, WHERE, parametreler, operatörler, fonksiyonlar, sıralama, sayfalama. */
@DisplayName("01 · JPQL temelleri")
class C01_BasicsTest extends JpqlTestBase {

    @Test
    @DisplayName("JPQL entity ve alan adlarıyla yazılır; tablo adı kullanınca sorgu hiç çalışmaz")
    void entityNamesNotTableNames() {
        List<Employee> all = em.createQuery("select e from Employee e", Employee.class).getResultList();
        assertThat(all).hasSize(12);

        assertThatThrownBy(() -> em.createQuery("select e from employees e"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("employees");

        // Yanlış alan adı da sorgu daha DB'ye gitmeden yakalanır
        assertThatThrownBy(() -> em.createQuery("select e from Employee e where e.salry > 1"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("salry");
        assertThat(sqlCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("Üretilen SQL tablo ve kolon adlarını kullanır: Employee → employees, salary → salary, department → department_id")
    void generatedSqlUsesMapping() {
        em.createQuery("select e.firstName from Employee e where e.department.code = 'IT'", String.class).getResultList();

        assertThat(lastSql()).contains("from employees").contains("first_name").contains("departments").contains("dept_code");
    }

    @Test
    @DisplayName("HQL'de 'select' yazmak şart değil: 'from Employee e where ...' de geçerli")
    void selectIsOptionalInHql() {
        List<Employee> rich = em.createQuery("from Employee e where e.salary > 100000 order by e.salary desc", Employee.class)
                .getResultList();
        assertThat(names(rich)).containsExactly("Ayşe", "Elif");
    }

    @Test
    @DisplayName("Named (:ad) ve positional (?1) parametre: değer SQL'e yazılmaz, '?' olarak bağlanır")
    void namedAndPositionalParameters() {
        List<Employee> named = em.createQuery("select e from Employee e where e.status = :status and e.salary >= :min", Employee.class)
                .setParameter("status", EmployeeStatus.ACTIVE)
                .setParameter("min", new BigDecimal("100000"))
                .getResultList();
        assertThat(names(named)).containsExactlyInAnyOrder("Ayşe", "Elif");
        assertThat(lastSql()).contains("status=?").contains("salary>=?").doesNotContain("100000");

        List<Employee> positional = em.createQuery("select e from Employee e where e.lastName = ?1", Employee.class)
                .setParameter(1, "Kaya")
                .getResultList();
        assertThat(names(positional)).containsExactly("Mehmet");
    }

    @Test
    @DisplayName("String birleştirerek sorgu kurmak SQL injection'dır; parametre bağlamak değildir")
    void stringConcatenationIsInjection() {
        String evil = "x' or '1'='1";

        List<Employee> concatenated = em.createQuery(
                "select e from Employee e where e.lastName = '" + evil + "'", Employee.class).getResultList();
        assertThat(concatenated).hasSize(12); // filtre delindi, herkes döndü

        List<Employee> bound = em.createQuery("select e from Employee e where e.lastName = :ln", Employee.class)
                .setParameter("ln", evil).getResultList();
        assertThat(bound).isEmpty();
    }

    @Test
    @DisplayName("BETWEEN uçları dahildir; IN bir koleksiyon parametresi alır")
    void betweenAndIn() {
        List<Employee> mid = em.createQuery(
                "select e from Employee e where e.salary between 70000 and 90000 order by e.salary desc", Employee.class).getResultList();
        assertThat(names(mid)).containsExactly("Deniz", "Zeynep", "Burak", "Selin", "Can");

        List<Employee> notActive = em.createQuery("select e from Employee e where e.status in :statuses", Employee.class)
                .setParameter("statuses", List.of(EmployeeStatus.ON_LEAVE, EmployeeStatus.TERMINATED))
                .getResultList();
        assertThat(names(notActive)).containsExactlyInAnyOrder("Can", "Selin");
    }

    @Test
    @DisplayName("LIKE: % sıfır ya da çok karakter, _ tek karakter; lower() ile büyük/küçük harf duyarsız")
    void like() {
        assertThat(names(em.createQuery("select e from Employee e where e.lastName like 'Y%'", Employee.class).getResultList()))
                .containsExactlyInAnyOrder("Ayşe", "Murat"); // Yılmaz, Yıldız
        assertThat(names(em.createQuery("select e from Employee e where e.firstName like '_e%'", Employee.class).getResultList()))
                .containsExactlyInAnyOrder("Mehmet", "Zeynep", "Selin", "Deniz", "Kerem"); // ikinci harfi 'e' olanlar
        assertThat(names(em.createQuery("select e from Employee e where lower(e.email) like :p", Employee.class)
                .setParameter("p", "%.k%").getResultList()))
                .containsExactlyInAnyOrder("Mehmet", "Selin"); // kaya, koc
    }

    @Test
    @DisplayName("NULL '=' ile karşılaştırılmaz: IS NULL kullanılır, '<>' de null satırları sessizce dışarıda bırakır")
    void nullSemantics() {
        assertThat(names(em.createQuery("select e from Employee e where e.salary is null", Employee.class).getResultList()))
                .containsExactlyInAnyOrder("Murat", "Gizem");
        assertThat(names(em.createQuery("select e from Employee e where e.department is null", Employee.class).getResultList()))
                .containsExactly("Kerem");

        // 12 kişi var, sadece Ayşe 120000 alıyor. "120000 olmayanlar" 11 değil 9: null maaşlı 2 kişi kayboldu.
        List<Employee> notAyse = em.createQuery("select e from Employee e where e.salary <> 120000", Employee.class).getResultList();
        assertThat(notAyse).hasSize(9);

        List<Employee> fixed = em.createQuery(
                "select e from Employee e where e.salary <> 120000 or e.salary is null", Employee.class).getResultList();
        assertThat(fixed).hasSize(11);
    }

    @Test
    @DisplayName("Koleksiyon operatörleri: IS EMPTY, SIZE(), MEMBER OF")
    void collectionOperators() {
        assertThat(names(em.createQuery("select e from Employee e where e.skills is empty", Employee.class).getResultList()))
                .containsExactly("Selin");
        assertThat(names(em.createQuery("select e from Employee e where size(e.assignments) >= 2", Employee.class).getResultList()))
                .containsExactlyInAnyOrder("Ayşe", "Mehmet", "Zeynep", "Burak");
        assertThat(names(em.createQuery("select e from Employee e where :s member of e.skills", Employee.class)
                .setParameter("s", "java").getResultList()))
                .containsExactlyInAnyOrder("Ayşe", "Mehmet", "Zeynep", "Murat");
    }

    @Test
    @DisplayName("Embedded alan yol ifadesiyle gezilir: e.address.city (join yok, aynı tablonun kolonu)")
    void embeddedPath() {
        List<Employee> ankara = em.createQuery("select e from Employee e where e.address.city = 'Ankara'", Employee.class).getResultList();
        assertThat(names(ankara)).containsExactlyInAnyOrder("Elif", "Burak", "Selin");
        assertThat(lastSql()).doesNotContain("join");
    }

    @Test
    @DisplayName("Enum: parametreyle, tam nitelikli adla ya da (HQL 6) kısa adla")
    void enumLiterals() {
        String fqn = "select e from Employee e where e.status = io.paramix.jpqllab.domain.EmployeeStatus.ON_LEAVE";
        String shortForm = "select e from Employee e where e.status = ON_LEAVE";
        assertThat(names(em.createQuery(fqn, Employee.class).getResultList())).containsExactly("Can");
        assertThat(names(em.createQuery(shortForm, Employee.class).getResultList())).containsExactly("Can");
        // @Enumerated(STRING) olduğu için SQL'de metin karşılaştırması var
        assertThat(lastSql()).contains("'on_leave'");
    }

    @Test
    @DisplayName("String fonksiyonları: concat, upper, length, substring, locate, trim")
    void stringFunctions() {
        Object[] row = em.createQuery("""
                select concat(upper(e.lastName), ', ', e.firstName),
                       length(e.lastName),
                       substring(e.email, 1, locate('@', e.email) - 1),
                       trim('  x  ')
                from Employee e where e.email = 'mehmet.kaya@corp.io'
                """, Object[].class).getSingleResult();
        assertThat(row).containsExactly("KAYA, Mehmet", 4, "mehmet.kaya", "x");
    }

    @Test
    @DisplayName("Tarih fonksiyonları: year(), extract()")
    void dateFunctions() {
        assertThat(names(em.createQuery("select e from Employee e where year(e.hireDate) = 2022", Employee.class).getResultList()))
                .containsExactlyInAnyOrder("Burak", "Selin");
        Integer month = em.createQuery("select extract(month from e.hireDate) from Employee e where e.firstName = 'Ayşe'", Integer.class)
                .getSingleResult();
        assertThat(month).isEqualTo(3);
    }

    @Test
    @DisplayName("CASE WHEN, COALESCE, NULLIF ve aritmetik")
    void caseCoalesceNullif() {
        List<Object[]> bands = em.createQuery("""
                select e.firstName,
                       case when e.salary >= 100000 then 'SENIOR'
                            when e.salary >= 80000  then 'MID'
                            when e.salary is null   then 'CONTRACT'
                            else 'JUNIOR' end
                from Employee e
                where e.firstName in ('Ayşe', 'Zeynep', 'Ece', 'Murat')
                order by e.firstName
                """, Object[].class).getResultList();
        assertThat(bands).extracting(r -> r[0] + "=" + r[1])
                .containsExactly("Ayşe=SENIOR", "Ece=JUNIOR", "Murat=CONTRACT", "Zeynep=MID");

        BigDecimal murat = em.createQuery("select coalesce(e.salary, 0) from Employee e where e.firstName = 'Murat'", BigDecimal.class)
                .getSingleResult();
        assertThat(murat).isEqualByComparingTo("0");

        // NULLIF(a, b): a = b ise null. Sıfıra bölmeyi önlemenin klasik yolu.
        BigDecimal monthly = em.createQuery("select e.salary / 12 from Employee e where e.firstName = 'Ayşe'", BigDecimal.class)
                .getSingleResult();
        assertThat(monthly).isEqualByComparingTo("10000");
        Object safe = em.createQuery("select 100 / nullif(0, 0) from Employee e where e.firstName = 'Ayşe'").getSingleResult();
        assertThat(safe).isNull();
    }

    @Test
    @DisplayName("ORDER BY: birden çok kolon, NULLS LAST")
    void orderBy() {
        List<Employee> bySalary = em.createQuery(
                "select e from Employee e order by e.salary desc nulls last, e.lastName", Employee.class).getResultList();
        assertThat(names(bySalary).subList(0, 3)).containsExactly("Ayşe", "Elif", "Mehmet");
        assertThat(names(bySalary).subList(10, 12)).containsExactly("Gizem", "Murat"); // null maaşlılar sonda, soyada göre

        // Hibernate, istenen sıra veritabanının varsayılanıyla aynıysa "nulls last"u SQL'e hiç yazmaz.
        // H2: NULL en küçük değer (DESC'te zaten sonda). PostgreSQL: NULL en büyük (DESC'te başta), bu yüzden yazar.
        if (isPostgres()) assertThat(lastSql()).contains("desc nulls last");
        else assertThat(lastSql()).contains("salary desc,").doesNotContain("nulls");
    }

    @Test
    @DisplayName("Sayfalama: setFirstResult / setMaxResults ya da HQL 6'da 'limit ... offset ...'")
    void paging() {
        List<Employee> page2 = em.createQuery("select e from Employee e order by e.salary desc nulls last", Employee.class)
                .setFirstResult(1).setMaxResults(3).getResultList();
        assertThat(names(page2)).containsExactly("Elif", "Mehmet", "Deniz");
        assertThat(lastSql()).contains("offset").contains("fetch first"); // H2 dialect; PostgreSQL'de "offset ? limit ?"

        List<Employee> hql = em.createQuery(
                "select e from Employee e order by e.salary desc nulls last limit 3 offset 1", Employee.class).getResultList();
        assertThat(names(hql)).containsExactly("Elif", "Mehmet", "Deniz");
    }

    @Test
    @DisplayName("getSingleResult: sonuç yoksa NoResultException, birden fazlaysa NonUniqueResultException")
    void singleResultPitfalls() {
        assertThatThrownBy(() -> em.createQuery("select e from Employee e where e.email = 'yok@corp.io'", Employee.class).getSingleResult())
                .isInstanceOf(NoResultException.class);
        assertThatThrownBy(() -> em.createQuery("select e from Employee e where e.status = ACTIVE", Employee.class).getSingleResult())
                .isInstanceOf(NonUniqueResultException.class);

        // Güvenli yol: getResultStream().findFirst() ya da Hibernate'in getSingleResultOrNull()
        assertThat(em.createQuery("select e from Employee e where e.email = 'yok@corp.io'", Employee.class)
                .getResultStream().findFirst()).isEmpty();
    }

    @Test
    @DisplayName("TypedQuery: entity tipi uyuşmazsa sorgu oluşturulurken, skaler tip uyuşmazsa çalıştırılırken patlar")
    void typedQueryChecksResultType() {
        // Department seçip Employee istemek: createQuery anında QueryTypeMismatchException
        assertThatThrownBy(() -> em.createQuery("select d from Department d", Employee.class))
                .isInstanceOf(org.hibernate.query.QueryTypeMismatchException.class);

        // String seçip Long istemek: Hibernate 6.6 bunu "Long'u String'den kur" diye yorumlar ve çalıştırırken patlar
        assertThatThrownBy(() -> em.createQuery("select e.firstName from Employee e", Long.class).getResultList())
                .isInstanceOf(org.hibernate.InstantiationException.class);

        // Tipsiz Query her şeyi Object olarak döner, cast hatası çalışma anına kalır
        List<?> raw = em.createQuery("select e.firstName, e.salary from Employee e").getResultList();
        assertThat(raw.get(0)).isInstanceOf(Object[].class);
    }
}
