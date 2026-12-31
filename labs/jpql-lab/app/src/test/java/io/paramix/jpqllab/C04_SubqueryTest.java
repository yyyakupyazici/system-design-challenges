package io.paramix.jpqllab;

import io.paramix.jpqllab.domain.Employee;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.*;

/** Bölüm 4 · docs/04-subquery.md: skaler, correlated, IN, EXISTS, ALL/ANY, SELECT içinde subquery, NOT IN tuzağı. */
@DisplayName("04 · Subquery")
class C04_SubqueryTest extends JpqlTestBase {

    @Test
    @DisplayName("Skaler subquery: genel ortalamanın (84.500) üstünde kazananlar")
    void scalarSubquery() {
        List<Employee> list = em.createQuery("""
                select e from Employee e
                where e.salary > (select avg(e2.salary) from Employee e2)
                order by e.salary desc
                """, Employee.class).getResultList();
        assertThat(names(list)).containsExactly("Ayşe", "Elif", "Mehmet", "Deniz", "Zeynep");
    }

    @Test
    @DisplayName("Correlated subquery: kendi departmanının ortalamasının üstünde kazananlar")
    void correlatedSubquery() {
        List<Employee> list = em.createQuery("""
                select e from Employee e
                where e.salary > (select avg(e2.salary) from Employee e2 where e2.department = e.department)
                order by e.salary desc
                """, Employee.class).getResultList();
        // IT ort. 93.250 → Ayşe, Mehmet | FIN ort. 85.667 → Elif | MKT ort. 75.000 → Deniz
        assertThat(names(list)).containsExactly("Ayşe", "Elif", "Mehmet", "Deniz");
    }

    @Test
    @DisplayName("IN (subquery): aktif projesi olan departmanların çalışanları")
    void inSubquery() {
        Long count = em.createQuery("""
                select count(e) from Employee e
                where e.department in (select p.department from Project p where p.status = ACTIVE)
                """, Long.class).getSingleResult();
        assertThat(count).isEqualTo(8); // IT (5) + FIN (3)
    }

    @Test
    @DisplayName("EXISTS / NOT EXISTS: satır çoğaltmadan 'en az bir' / 'hiç'")
    void existsAndNotExists() {
        List<Employee> idle = em.createQuery("""
                select e from Employee e
                where not exists (select 1 from Assignment a where a.employee = e)
                """, Employee.class).getResultList();
        assertThat(names(idle)).containsExactlyInAnyOrder("Ece", "Selin", "Kerem");

        List<Employee> onActive = em.createQuery("""
                select e from Employee e
                where exists (select 1 from Assignment a where a.employee = e and a.project.status = ACTIVE)
                """, Employee.class).getResultList();
        assertThat(names(onActive)).containsExactlyInAnyOrder("Ayşe", "Mehmet", "Zeynep", "Murat", "Elif", "Burak");
    }

    @Test
    @DisplayName("JOIN ile 'en az bir' DB'de satırları çoğaltır; Hibernate 6 entity'leri bellekte tekilleştirse de skaler sonuçta tekrar görünür")
    void joinDuplicatesExistsDoesNot() {
        List<Employee> entities = em.createQuery(
                "select e from Employee e join e.assignments a where a.project.status = ACTIVE", Employee.class).getResultList();
        assertThat(entities).hasSize(6); // Hibernate 6 aynı entity'yi tek kez döndürür...

        List<String> scalar = em.createQuery(
                "select e.firstName from Employee e join e.assignments a where a.project.status = ACTIVE", String.class).getResultList();
        assertThat(scalar).hasSize(8);   // ...ama DB 8 satır üretti: Ayşe ve Zeynep iki aktif projede
        assertThat(scalar).filteredOn("Ayşe"::equals).hasSize(2);
    }

    @Test
    @DisplayName("ALL / ANY: bir kümenin tamamıyla ya da herhangi biriyle karşılaştır")
    void allAndAny() {
        List<Employee> aboveAllFin = em.createQuery("""
                select e from Employee e
                where e.salary > all (select f.salary from Employee f where f.department.code = 'FIN')
                """, Employee.class).getResultList();
        assertThat(names(aboveAllFin)).containsExactly("Ayşe");

        List<Employee> belowSomeMkt = em.createQuery("""
                select e from Employee e
                where e.salary < any (select m.salary from Employee m where m.department.code = 'MKT')
                """, Employee.class).getResultList();
        assertThat(names(belowSomeMkt)).containsExactlyInAnyOrder("Zeynep", "Burak", "Selin", "Can", "Kerem", "Ece");
    }

    @Test
    @DisplayName("SELECT içinde subquery: departman başına proje sayısı, join ve group by olmadan")
    void subqueryInSelect() {
        List<Object[]> rows = em.createQuery("""
                select d.code, (select count(p) from Project p where p.department = d)
                from Department d order by d.code
                """, Object[].class).getResultList();
        assertThat(rows).extracting(r -> r[0] + "=" + r[1]).containsExactly("FIN=2", "IT=3", "LEG=0", "MKT=1");
    }

    @Test
    @DisplayName("TUZAK: NOT IN listesinde tek bir NULL varsa sonuç her zaman boştur")
    void notInWithNull() {
        // "Yönetici olmayanlar". manager_id kolonunda null'lar var → x NOT IN (1, 2, null) hiçbir zaman TRUE olmaz.
        List<Employee> broken = em.createQuery("""
                select e from Employee e
                where e.id not in (select x.manager.id from Employee x)
                """, Employee.class).getResultList();
        assertThat(broken).isEmpty();

        List<Employee> fixedFilter = em.createQuery("""
                select e from Employee e
                where e.id not in (select x.manager.id from Employee x where x.manager is not null)
                """, Employee.class).getResultList();
        assertThat(fixedFilter).hasSize(8); // 12 - 4 yönetici (Ayşe, Mehmet, Elif, Deniz)

        List<Employee> fixedExists = em.createQuery("""
                select e from Employee e
                where not exists (select 1 from Employee x where x.manager = e)
                """, Employee.class).getResultList();
        assertThat(fixedExists).hasSize(8);
    }

    @Test
    @DisplayName("HAVING içinde subquery: toplam maaşı departman ortalamasının üstünde olan departmanlar")
    void subqueryInHaving() {
        List<String> rows = em.createQuery("""
                select d.code from Department d join d.employees e
                group by d.code
                having sum(e.salary) > (select sum(x.salary) / count(distinct x.department) from Employee x where x.department is not null)
                """, String.class).getResultList();
        // toplamlar: IT 373k, FIN 257k, MKT 150k → ortalama 260k
        assertThat(rows).containsExactly("IT");
    }
}
