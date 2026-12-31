package io.paramix.jpqllab;

import io.paramix.jpqllab.domain.Department;
import io.paramix.jpqllab.domain.Employee;
import org.hibernate.Hibernate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.*;

/** Bölüm 2 · docs/02-joinler.md: implicit, inner, left, fetch, ON, self, entity join, kalıtım, tuzaklar. */
@DisplayName("02 · Join'ler")
class C02_JoinTest extends JpqlTestBase {

    @Test
    @DisplayName("Implicit join (e.department.name) INNER JOIN'dir: departmanı olmayan Kerem sessizce kaybolur")
    void implicitJoinIsInner() {
        List<Object[]> implicit = em.createQuery("select e.firstName, e.department.name from Employee e", Object[].class)
                .getResultList();
        assertThat(implicit).hasSize(11); // 12 değil
        assertThat(lastSql()).contains("join departments");

        List<Object[]> left = em.createQuery(
                "select e.firstName, d.name from Employee e left join e.department d", Object[].class).getResultList();
        assertThat(left).hasSize(12);
        assertThat(left).filteredOn(r -> r[0].equals("Kerem")).singleElement().satisfies(r -> assertThat(r[1]).isNull());
    }

    @Test
    @DisplayName("FK'ya erişmek join gerektirmez: e.department.id doğrudan department_id kolonudur")
    void foreignKeyAccessNeedsNoJoin() {
        em.createQuery("select e.firstName from Employee e where e.department.id is not null", String.class).getResultList();
        assertThat(lastSql()).doesNotContain("join").contains("department_id is not null");
    }

    @Test
    @DisplayName("INNER vs LEFT JOIN: çalışanı olmayan Hukuk sadece LEFT JOIN'de görünür")
    void innerVersusLeft() {
        List<String> inner = em.createQuery(
                "select distinct d.code from Department d join d.employees e order by d.code", String.class).getResultList();
        assertThat(inner).containsExactly("FIN", "IT", "MKT");

        List<String> left = em.createQuery(
                "select distinct d.code from Department d left join d.employees e order by d.code", String.class).getResultList();
        assertThat(left).containsExactly("FIN", "IT", "LEG", "MKT");
    }

    @Test
    @DisplayName("Lazy ManyToOne + döngü = N+1: 1 sorgu çalışanlar + her farklı departman için 1 sorgu")
    void nPlusOne() {
        List<Employee> list = em.createQuery("select e from Employee e where e.department is not null", Employee.class)
                .getResultList();
        list.forEach(e -> e.getDepartment().getName()); // her farklı departman için ayrı SELECT

        assertThat(sqlCount()).isEqualTo(1 + 3); // IT, FIN, MKT
    }

    @Test
    @DisplayName("JOIN FETCH: ilişki aynı SQL'de yüklenir, döngü ek sorgu atmaz")
    void joinFetchSolvesNPlusOne() {
        List<Employee> list = em.createQuery(
                "select e from Employee e join fetch e.department", Employee.class).getResultList();
        list.forEach(e -> e.getDepartment().getName());

        assertThat(sqlCount()).isEqualTo(1);
        assertThat(Hibernate.isInitialized(list.get(0).getDepartment())).isTrue();
    }

    @Test
    @DisplayName("Sade JOIN filtreler ama yüklemez: ilişki hâlâ lazy proxy")
    void plainJoinDoesNotFetch() {
        List<Employee> list = em.createQuery(
                "select e from Employee e join e.department d where d.code = 'FIN'", Employee.class).getResultList();
        assertThat(list).hasSize(3);
        assertThat(Hibernate.isInitialized(list.get(0).getDepartment())).isFalse();
    }

    @Test
    @DisplayName("Koleksiyon fetch: Hibernate 6 kök entity'leri kendisi tekilleştirir (distinct gerekmez)")
    void collectionFetchDeduplicates() {
        List<Department> depts = em.createQuery(
                "select d from Department d left join fetch d.employees order by d.code", Department.class).getResultList();

        assertThat(depts).extracting(Department::getCode).containsExactly("FIN", "IT", "LEG", "MKT");
        assertThat(depts.get(1).getEmployees()).hasSize(5);
        assertThat(depts.get(2).getEmployees()).isEmpty();
        assertThat(sqlCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("JOIN ... ON: koşul join'e eklenir, LEFT JOIN'in sol tarafı korunur; WHERE ise satırları atar")
    void joinOnVersusWhere() {
        List<Object[]> on = em.createQuery("""
                select d.code, p.code from Department d
                left join d.projects p on p.status = ACTIVE
                order by d.code, p.code
                """, Object[].class).getResultList();
        assertThat(on).extracting(r -> r[0] + ":" + r[1])
                .containsExactly("FIN:RISK", "IT:K8S", "IT:PAY", "LEG:null", "MKT:null");

        List<Object[]> where = em.createQuery("""
                select d.code, p.code from Department d
                left join d.projects p
                where p.status = ACTIVE
                order by d.code, p.code
                """, Object[].class).getResultList();
        assertThat(where).extracting(r -> r[0] + ":" + r[1]).containsExactly("FIN:RISK", "IT:K8S", "IT:PAY");
    }

    @Test
    @DisplayName("TUZAK: fetch edilen koleksiyonu WHERE ile filtrelemek entity'nin koleksiyonunu eksik doldurur")
    void filteringAFetchedCollectionCorruptsIt() {
        Department it = em.createQuery("""
                select d from Department d
                join fetch d.projects p
                where d.code = 'IT' and p.status = ACTIVE
                """, Department.class).getSingleResult();

        // IT'nin 3 projesi var (PAY, K8S, CRM) ama entity sadece 2'sini biliyor. Bu nesne kaydedilirse ya da
        // aynı persistence context'te başka yerde kullanılırsa "CRM yok" sanılır.
        assertThat(it.getProjects()).hasSize(2);

        em.clear();
        Department fresh = em.createQuery("select d from Department d where d.code = 'IT'", Department.class).getSingleResult();
        assertThat(fresh.getProjects()).hasSize(3);
    }

    @Test
    @DisplayName("Self join: çalışan ve yöneticisi aynı tablodan")
    void selfJoin() {
        List<String> ayseTeam = em.createQuery(
                "select e.firstName from Employee e join e.manager m where m.firstName = 'Ayşe' order by e.firstName", String.class)
                .getResultList();
        assertThat(ayseTeam).containsExactly("Mehmet", "Zeynep");

        List<Object[]> withManager = em.createQuery(
                "select e.firstName, m.firstName from Employee e left join e.manager m where e.firstName in ('Can', 'Elif')",
                Object[].class).getResultList();
        assertThat(withManager).extracting(r -> r[0] + "→" + r[1]).containsExactlyInAnyOrder("Can→Mehmet", "Elif→null");
    }

    @Test
    @DisplayName("Çok adımlı join: Employee → Assignment → Project → Department")
    void multiHopJoin() {
        List<String> finProjectPeople = em.createQuery("""
                select distinct e.firstName
                from Employee e
                join e.assignments a
                join a.project p
                where p.department.code = 'FIN'
                order by e.firstName
                """, String.class).getResultList();
        assertThat(finProjectPeople).containsExactly("Burak", "Elif");
    }

    @Test
    @DisplayName("Entity join: mapping'i olmayan iki entity'yi ON ile birleştir (AuditLog ↔ Employee)")
    void entityJoinWithoutMapping() {
        List<Object[]> rows = em.createQuery("""
                select l.action, e.firstName
                from AuditLog l
                left join Employee e on e.email = l.actorEmail
                order by l.createdAt
                """, Object[].class).getResultList();
        assertThat(rows).hasSize(5);
        assertThat(rows).filteredOn(r -> r[1] == null).hasSize(1); // ghost@corp.io bir çalışan değil
    }

    @Test
    @DisplayName("Theta join (virgülle FROM): koşul WHERE'de, ilişki gerekmez")
    void thetaJoin() {
        List<Object[]> sameCity = em.createQuery("""
                select e.firstName, d.code
                from Employee e, Department d
                where e.address.city = d.location.city
                """, Object[].class).getResultList();
        // İstanbul'da 5 kişi × 2 departman (IT, LEG) + Ankara 3 × FIN + İzmir 2 × MKT
        assertThat(sameCity).hasSize(5 * 2 + 3 + 2);
    }

    @Test
    @DisplayName("ElementCollection'a join: değerler satır olarak gelir")
    void joinElementCollection() {
        List<Object[]> rows = em.createQuery(
                "select e.firstName, s from Employee e join e.skills s where s like 'k%' order by e.firstName", Object[].class)
                .getResultList();
        assertThat(rows).extracting(r -> r[0] + ":" + r[1]).containsExactly("Ayşe:kubernetes", "Murat:kubernetes");
    }

    @Test
    @DisplayName("İki List (bag) koleksiyonunu aynı anda fetch etmek MultipleBagFetchException verir")
    void multipleBagFetch() {
        assertThatThrownBy(() -> em.createQuery("""
                select d from Department d
                left join fetch d.employees
                left join fetch d.projects
                """, Department.class).getResultList())
                .hasStackTraceContaining("MultipleBagFetchException");
    }

    @Test
    @DisplayName("Çözüm: koleksiyonları ayrı sorgularla fetch et; persistence context iki sonucu aynı nesnelerde birleştirir")
    void fetchCollectionsInSeparateQueries() {
        List<Department> depts = em.createQuery(
                "select d from Department d left join fetch d.employees", Department.class).getResultList();
        em.createQuery("select d from Department d left join fetch d.projects where d in :depts", Department.class)
                .setParameter("depts", depts).getResultList();

        Department it = depts.stream().filter(d -> d.getCode().equals("IT")).findFirst().orElseThrow();
        assertThat(Hibernate.isInitialized(it.getEmployees())).isTrue();
        assertThat(Hibernate.isInitialized(it.getProjects())).isTrue();
        assertThat(it.getEmployees()).hasSize(5);
        assertThat(it.getProjects()).hasSize(3);
        assertThat(sqlCount()).isEqualTo(2);
    }

    @Test
    @DisplayName("Kalıtım: TREAT ile alt sınıfın alanına eriş, TYPE ile sınıfa göre filtrele")
    void treatAndType() {
        List<String> expensive = em.createQuery(
                "select e.firstName from Employee e where treat(e as Contractor).hourlyRate > 800", String.class).getResultList();
        assertThat(expensive).containsExactly("Murat");

        Long plainEmployees = em.createQuery("select count(e) from Employee e where type(e) = Employee", Long.class)
                .getSingleResult();
        assertThat(plainEmployees).isEqualTo(10);
        assertThat(lastSql()).contains("emp_type");
    }
}
