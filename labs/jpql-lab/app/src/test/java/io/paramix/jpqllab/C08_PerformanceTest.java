package io.paramix.jpqllab;

import io.paramix.jpqllab.domain.Department;
import io.paramix.jpqllab.domain.Employee;
import io.paramix.jpqllab.dto.EmployeeSummary;
import io.paramix.jpqllab.repository.EmployeeRepository;
import io.paramix.jpqllab.support.SqlCapture;
import org.hibernate.Session;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;

import static org.assertj.core.api.Assertions.*;

/** Bölüm 8 · docs/08-performans-ve-tuzaklar.md: N+1'in üç çözümü, koleksiyon + sayfalama, IN padding, plan cache, DTO. */
@DisplayName("08 · Performans ve tuzaklar")
class C08_PerformanceTest extends JpqlTestBase {

    @Autowired
    EmployeeRepository employees;

    @Test
    @DisplayName("N+1 (koleksiyon): 4 departman + her biri için çalışan listesi = 5 SQL")
    void nPlusOneOnCollection() {
        List<Department> depts = em.createQuery("select d from Department d", Department.class).getResultList();
        depts.forEach(d -> d.getEmployees().size());
        assertThat(sqlCount()).isEqualTo(1 + 4);
    }

    @Test
    @DisplayName("Çözüm 1: JOIN FETCH → 1 SQL")
    void fixWithJoinFetch() {
        List<Department> depts = em.createQuery("select d from Department d left join fetch d.employees", Department.class)
                .getResultList();
        depts.forEach(d -> d.getEmployees().size());
        assertThat(sqlCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("Çözüm 2: batch fetching → 1 + 1 SQL (IN ile toplu yükleme), sayfalamayı bozmaz")
    void fixWithBatchFetching() {
        em.unwrap(Session.class).setFetchBatchSize(16); // global karşılığı: hibernate.default_batch_fetch_size
        List<Department> depts = em.createQuery("select d from Department d", Department.class).getResultList();
        depts.forEach(d -> d.getEmployees().size());

        assertThat(sqlCount()).isEqualTo(2);
        assertThat(lastSql()).contains("department_id");
    }

    @Test
    @DisplayName("TUZAK: koleksiyon fetch + setMaxResults → LIMIT SQL'e gitmez, tüm satırlar çekilip bellekte kesilir")
    void collectionFetchWithPagingIsInMemory() {
        List<Department> two = em.createQuery("select d from Department d left join fetch d.employees order by d.code", Department.class)
                .setMaxResults(2).getResultList();

        assertThat(two).extracting(Department::getCode).containsExactly("FIN", "IT");
        // HHH90003004 uyarısı loglanır; SQL'de limit/offset/fetch first yok
        assertThat(lastSql()).doesNotContain("limit").doesNotContain("fetch first").doesNotContain("offset");
    }

    @Test
    @DisplayName("Çözüm: önce ID'leri sayfala, sonra o ID'ler için fetch et (2 SQL, ikisi de DB'de sınırlı)")
    void twoStepPaging() {
        List<Long> ids = em.createQuery("select d.id from Department d order by d.code", Long.class)
                .setMaxResults(2).getResultList();
        assertThat(lastSql()).containsAnyOf("limit", "fetch first");

        List<Department> page = em.createQuery(
                "select d from Department d left join fetch d.employees where d.id in :ids order by d.code", Department.class)
                .setParameter("ids", ids).getResultList();

        assertThat(page).extracting(Department::getCode).containsExactly("FIN", "IT");
        assertThat(page.get(1).getEmployees()).hasSize(5);
        assertThat(sqlCount()).isEqualTo(2);
    }

    @Test
    @DisplayName("IN listesi doldurma (in_clause_parameter_padding): 3 değer → 4 placeholder, plan cache şişmez")
    void inClausePadding() {
        em.createQuery("select e from Employee e where e.lastName in :names", Employee.class)
                .setParameter("names", List.of("Kaya", "Demir", "Koç")).getResultList();

        String in = lastSql().substring(lastSql().indexOf(" in ("));
        long placeholders = in.substring(0, in.indexOf(')')).chars().filter(c -> c == '?').count();
        assertThat(placeholders).isEqualTo(4);
    }

    @Test
    @DisplayName("Query plan cache: aynı JPQL ikinci kez parse edilmez")
    void queryPlanCache() {
        String jpql = "select e from Employee e where e.status = :s and e.salary > :min";
        for (int i = 0; i < 3; i++) {
            em.createQuery(jpql, Employee.class)
                    .setParameter("s", io.paramix.jpqllab.domain.EmployeeStatus.ACTIVE)
                    .setParameter("min", java.math.BigDecimal.ONE)
                    .getResultList();
        }
        assertThat(stats().getQueryPlanCacheHitCount()).isGreaterThanOrEqualTo(2);
    }

    @Test
    @DisplayName("DTO projection entity'den daha az kolon okur ve persistence context'e hiçbir şey koymaz")
    void dtoReadsLess() {
        em.createQuery("select e from Employee e join fetch e.department", Employee.class).getResultList();
        String entitySql = lastSql();
        int managedAfterEntity = em.unwrap(Session.class).getStatistics().getEntityCount();

        reset();
        em.createQuery("""
                select new io.paramix.jpqllab.dto.EmployeeSummary(e.firstName, e.department.name, e.salary)
                from Employee e
                """, EmployeeSummary.class).getResultList();
        String dtoSql = lastSql();
        int managedAfterDto = em.unwrap(Session.class).getStatistics().getEntityCount();

        assertThat(columns(dtoSql)).isLessThan(columns(entitySql));
        assertThat(managedAfterEntity).isGreaterThan(0);
        assertThat(managedAfterDto).isZero();
    }

    @Test
    @DisplayName("exists sorgusu ilk satırda durur; count(*) tüm satırları sayar")
    void existsStopsEarly() {
        employees.existsByEmail("ayse.yilmaz@corp.io");
        assertThat(lastSql()).containsAnyOf("fetch first", "limit");
    }

    @Test
    @DisplayName("Kartezyen çarpım: iki koleksiyona join satır sayısını çarpar")
    void cartesianProduct() {
        Long rows = em.createQuery("""
                select count(*) from Employee e
                join e.skills s
                join e.assignments a
                where e.firstName = 'Ayşe'
                """, Long.class).getSingleResult();
        assertThat(rows).isEqualTo(3 * 2); // 3 skill × 2 atama: tek kişi için 6 satır
    }

    private static int columns(String sql) {
        String select = sql.substring(0, sql.indexOf(" from "));
        return select.split(",").length;
    }
}
