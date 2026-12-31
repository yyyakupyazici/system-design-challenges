package io.paramix.jpqllab;

import io.paramix.jpqllab.domain.EmployeeStatus;
import io.paramix.jpqllab.dto.DepartmentStats;
import io.paramix.jpqllab.dto.EmployeeSummary;
import io.paramix.jpqllab.query.ReportQueries;
import jakarta.persistence.Tuple;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.*;

/** Bölüm 3 · docs/03-projeksiyon-ve-gruplama.md: skaler, Object[], Tuple, DTO, map; aggregate, GROUP BY, HAVING. */
@DisplayName("03 · Projection ve aggregation")
class C03_ProjectionAggregationTest extends JpqlTestBase {

    @Autowired
    ReportQueries reports;

    @Test
    @DisplayName("Tek kolon: List<String>; entity değil, persistence context'e de girmez")
    void scalar() {
        List<String> emails = em.createQuery("select e.email from Employee e where e.department.code = 'FIN' order by e.email",
                String.class).getResultList();
        assertThat(emails).containsExactly("burak.arslan@corp.io", "elif.sahin@corp.io", "selin.koc@corp.io");
    }

    @Test
    @DisplayName("Çok kolon: Object[] (indeksle) ya da Tuple (alias ile)")
    void objectArrayAndTuple() {
        Object[] row = em.createQuery("select e.firstName, e.salary from Employee e where e.email = 'ayse.yilmaz@corp.io'",
                Object[].class).getSingleResult();
        assertThat(row[0]).isEqualTo("Ayşe");
        assertThat((BigDecimal) row[1]).isEqualByComparingTo("120000");

        Tuple t = em.createQuery("select e.firstName as name, e.department.code as dept from Employee e where e.lastName = 'Kaya'",
                Tuple.class).getSingleResult();
        assertThat(t.get("name", String.class)).isEqualTo("Mehmet");
        assertThat(t.get("dept", String.class)).isEqualTo("IT");
    }

    @Test
    @DisplayName("Constructor expression: select new ...EmployeeSummary(...) doğrudan DTO üretir, sadece gereken kolonlar okunur")
    void constructorExpression() {
        List<EmployeeSummary> list = em.createQuery("""
                select new io.paramix.jpqllab.dto.EmployeeSummary(concat(e.firstName, ' ', e.lastName), d.name, e.salary)
                from Employee e join e.department d
                where e.salary > 90000
                order by e.salary desc
                """, EmployeeSummary.class).getResultList();

        assertThat(list).extracting(EmployeeSummary::fullName).containsExactly("Ayşe Yılmaz", "Elif Şahin", "Mehmet Kaya");
        assertThat(lastSql()).doesNotContain("hire_date").doesNotContain("email");
    }

    @Test
    @DisplayName("HQL 6: select new map(...) ve select new list(...)")
    @SuppressWarnings("unchecked")
    void newMapAndList() {
        @SuppressWarnings("unchecked")
        Map<String, Object> m = (Map<String, Object>) em.createQuery(
                "select new map(e.firstName as name, e.status as status) from Employee e where e.lastName = 'Öztürk'")
                .getSingleResult();
        assertThat(m).containsEntry("name", "Can").containsEntry("status", EmployeeStatus.ON_LEAVE);

        List<Object> l = (List<Object>) em.createQuery("select new list(e.firstName, e.lastName) from Employee e where e.lastName = 'Polat'")
                .getSingleResult();
        assertThat(l).containsExactly("Ece", "Polat");
    }

    @Test
    @DisplayName("Aggregate'ler NULL'u yok sayar: count(e)=12 ama count(e.salary)=10, AVG 10 kişiye böler")
    void aggregatesIgnoreNull() {
        Object[] r = em.createQuery("""
                select count(e), count(e.salary), count(distinct e.department), sum(e.salary), avg(e.salary),
                       avg(coalesce(e.salary, 0)), min(e.hireDate), max(e.salary)
                from Employee e
                """, Object[].class).getSingleResult();

        assertThat(r[0]).isEqualTo(12L);
        assertThat(r[1]).isEqualTo(10L);
        assertThat(r[2]).isEqualTo(3L);
        assertThat((BigDecimal) r[3]).isEqualByComparingTo("845000");
        assertThat((Double) r[4]).isEqualTo(84_500.0);                        // 845000 / 10
        assertThat((Double) r[5]).isCloseTo(70_416.67, within(0.01));        // 845000 / 12
        assertThat(r[6]).hasToString("2017-11-20");
        assertThat((BigDecimal) r[7]).isEqualByComparingTo("120000");
    }

    @Test
    @DisplayName("Dönüş tipleri: count → Long, avg → Double, sum(BigDecimal) → BigDecimal, sum(int) → Long")
    void aggregateResultTypes() {
        Object[] r = em.createQuery("select count(a), avg(a.hours), sum(a.hours), sum(e.salary) from Assignment a join a.employee e",
                Object[].class).getSingleResult();
        assertThat(r[0]).isInstanceOf(Long.class);
        assertThat(r[1]).isInstanceOf(Double.class);
        assertThat(r[2]).isInstanceOf(Long.class).isEqualTo(1350L);
        assertThat(r[3]).isInstanceOf(BigDecimal.class);
    }

    @Test
    @DisplayName("GROUP BY + HAVING + DTO: departman istatistikleri (LEFT JOIN ile boş departman da dahil)")
    void groupByHaving() {
        List<DepartmentStats> all = reports.departmentStats(0);
        assertThat(all).extracting(DepartmentStats::department)
                .containsExactly("Bilgi Teknolojileri", "Finans", "Pazarlama", "Hukuk");

        DepartmentStats it = all.get(0);
        assertThat(it.headcount()).isEqualTo(5);                              // Murat dahil
        assertThat(it.totalSalary()).isEqualByComparingTo("373000");
        assertThat(it.avgSalary()).isEqualTo(93_250.0);                       // Murat'ın null maaşı ortalamaya girmez
        assertThat(it.maxSalary()).isEqualByComparingTo("120000");

        DepartmentStats legal = all.get(3);
        assertThat(legal.headcount()).isZero();
        assertThat(legal.totalSalary()).isEqualByComparingTo("0");           // coalesce(sum, 0)
        assertThat(legal.avgSalary()).isNull();

        assertThat(reports.departmentStats(3)).hasSize(3);                    // HAVING count(e) >= 3
    }

    @Test
    @DisplayName("TUZAK: LEFT JOIN + count(*) boş departmanı 1 sayar; count(e) 0 sayar")
    void countStarWithLeftJoin() {
        List<Object[]> rows = em.createQuery("""
                select d.code, count(*), count(e)
                from Department d left join d.employees e
                where d.code = 'LEG'
                group by d.code
                """, Object[].class).getResultList();
        assertThat(rows.get(0)).containsExactly("LEG", 1L, 0L);
    }

    @Test
    @DisplayName("Enum'a göre gruplama")
    void groupByEnum() {
        List<Object[]> rows = em.createQuery("select e.status, count(e) from Employee e group by e.status order by count(e) desc",
                Object[].class).getResultList();
        assertThat(rows).extracting(r -> r[0] + "=" + r[1]).containsExactly("ACTIVE=10", "ON_LEAVE=1", "TERMINATED=1");
    }

    @Test
    @DisplayName("Birden çok kolona göre gruplama ve aggregate'e göre sıralama")
    void groupByMultipleColumns() {
        List<Object[]> rows = em.createQuery("""
                select p.department.code, a.role, sum(a.hours)
                from Assignment a join a.project p
                group by p.department.code, a.role
                order by sum(a.hours) desc
                """, Object[].class).getResultList();
        assertThat(rows.get(0)).containsExactly("IT", io.paramix.jpqllab.domain.AssignmentRole.DEV, 700L);
    }

    @Test
    @DisplayName("DISTINCT: tekrar eden değerleri at")
    void distinct() {
        List<String> cities = em.createQuery("select distinct e.address.city from Employee e order by e.address.city", String.class)
                .getResultList();
        assertThat(cities).containsExactly("Ankara", "Bursa", "Kocaeli", "İstanbul", "İzmir");
    }

    @Test
    @DisplayName("CASE ile koşullu aggregation (pivot): departman başına proje durumları")
    void pivotWithCase() {
        List<Object[]> rows = reports.projectStatusPivot();
        assertThat(rows).extracting(r -> r[0] + " aktif=" + r[1] + " biten=" + r[2] + " diğer=" + r[3])
                .containsExactly(
                        "FIN aktif=1 biten=0 diğer=1",
                        "IT aktif=2 biten=1 diğer=0",
                        "LEG aktif=0 biten=0 diğer=0",
                        "MKT aktif=0 biten=0 diğer=1");
    }

    @Test
    @DisplayName("Toplam maaş bordrosu: boş sonuçta sum() null döner, coalesce ile 0'a çevrilir")
    void sumOfNothingIsNull() {
        BigDecimal none = em.createQuery("select sum(e.salary) from Employee e where e.department.code = 'LEG'", BigDecimal.class)
                .getSingleResult();
        assertThat(none).isNull();
        assertThat(reports.totalPayroll()).isEqualByComparingTo("845000");
    }
}
