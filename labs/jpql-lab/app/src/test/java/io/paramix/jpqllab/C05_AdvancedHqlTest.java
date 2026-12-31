package io.paramix.jpqllab;

import io.paramix.jpqllab.domain.Contractor;
import io.paramix.jpqllab.domain.Employee;
import io.paramix.jpqllab.dto.SalaryRank;
import io.paramix.jpqllab.query.ReportQueries;
import jakarta.persistence.Tuple;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.*;

/**
 * Bölüm 5 · docs/05-hql6-ileri.md: standart JPQL'in ötesi.
 * Window function, CTE, recursive CTE, FROM içinde subquery, UNION/INTERSECT/EXCEPT, polimorfizm, tarih aritmetiği.
 */
@DisplayName("05 · Hibernate 6 HQL: ileri sorgular")
class C05_AdvancedHqlTest extends JpqlTestBase {

    @Autowired
    ReportQueries reports;

    @Test
    @DisplayName("Window function: dense_rank() ve avg() over (partition by ...) satırları gruplamadan")
    void windowFunctions() {
        List<SalaryRank> ranks = reports.salaryRanks();

        List<SalaryRank> it = ranks.stream().filter(r -> r.department().equals("Bilgi Teknolojileri")).toList();
        assertThat(it).extracting(r -> r.fullName() + "#" + r.rankInDepartment())
                .containsExactly("Ayşe Yılmaz#1", "Mehmet Kaya#2", "Zeynep Demir#3", "Can Öztürk#4");
        assertThat(it).allSatisfy(r -> assertThat(r.departmentAvg()).isEqualByComparingTo("93250"));
        assertThat(ranks).hasSize(9); // null maaşlı contractor'lar ve departmansız Kerem yok
    }

    @Test
    @DisplayName("Window: lag() ile bir önceki satıra bak, sum() over ile kümülatif toplam")
    void lagAndRunningTotal() {
        List<Object[]> rows = em.createQuery("""
                select e.firstName,
                       e.salary,
                       lag(e.salary) over (order by e.salary desc),
                       sum(e.salary) over (order by e.salary desc rows between unbounded preceding and current row)
                from Employee e
                where e.department.code = 'IT' and e.salary is not null
                order by e.salary desc
                """, Object[].class).getResultList();

        assertThat(rows.get(0)[2]).isNull();                                    // ilk satırın öncesi yok
        assertThat(rows.get(1)[2]).hasToString("120000.00");                    // Mehmet'ten önce Ayşe
        assertThat(rows.get(3)[3]).hasToString("373000.00");                    // son satırda toplam
    }

    @Test
    @DisplayName("FROM içinde subquery (derived table): her departmanın en çok kazanan 2 kişisi")
    void derivedTableTopN() {
        List<Tuple> top = reports.topEarnersPerDepartment(2);
        assertThat(top).extracting(t -> t.get("dept") + ":" + t.get("fullName")).containsExactly(
                "Bilgi Teknolojileri:Ayşe Yılmaz", "Bilgi Teknolojileri:Mehmet Kaya",
                "Finans:Elif Şahin", "Finans:Burak Arslan",
                "Pazarlama:Deniz Aydın", "Pazarlama:Ece Polat");
    }

    @Test
    @DisplayName("CTE (WITH): proje başına saat toplamı, sonra ortalamanın üstündekiler")
    void cte() {
        List<Tuple> rows = reports.projectLoadAboveAverage();
        // toplamlar: PAY 420, K8S 340, RISK 240, BRAND 180, CRM 140, AUDIT 30 → ortalama 225
        assertThat(rows).extracting(t -> t.get("code") + "=" + t.get("total")).containsExactly("PAY=420", "K8S=340", "RISK=240");
        // Aynı HQL, iki farklı SQL: PostgreSQL'de gerçek "with", H2'de Hibernate CTE'yi FROM içine derived table olarak gömüyor
        if (isPostgres()) assertThat(lastSql()).startsWith("with projecthours");
        else assertThat(lastSql()).doesNotStartWith("with").contains("group by a1_0.project_id");
    }

    @Test
    @DisplayName("Recursive CTE: Ayşe'nin altındaki tüm hiyerarşi, derinliğiyle")
    void recursiveCte() {
        List<Tuple> chain = reports.orgChartUnder("ayse.yilmaz@corp.io");
        assertThat(chain).extracting(t -> t.get("name") + "@" + t.get("depth"))
                .containsExactly("Ayşe@0", "Mehmet@1", "Zeynep@1", "Can@2");
    }

    @Test
    @DisplayName("TUZAK: 'select ... union select ... order by' içindeki ORDER BY sadece SON sorguya bağlanır")
    void orderByAfterUnionBindsToLastQuery() {
        em.createQuery("""
                select l.actorEmail from AuditLog l where l.action = 'LOGIN'
                union
                select a.employee.email from Assignment a where a.role = LEAD
                order by 1
                """, String.class).getResultList();

        // Üretilen SQL: "... union (select ... order by 1)". Sonuç sırası garanti değil; H2'de tesadüfen sıralı görünür,
        // PostgreSQL'de "ghost@corp.io" başa gelir. Çözüm: birleşimi derived table'a sar (ReportQueries).
        assertThat(lastSql()).contains("union (select").endsWith("order by 1)");
    }

    @Test
    @DisplayName("UNION, INTERSECT, EXCEPT")
    void setOperations() {
        assertThat(reports.everyoneWhoLoggedInOrLeadsAProject()).containsExactly(
                "ayse.yilmaz@corp.io", "deniz.aydin@corp.io", "elif.sahin@corp.io", "ghost@corp.io", "mehmet.kaya@corp.io");

        List<String> both = em.createQuery("""
                select l.actorEmail from AuditLog l where l.action = 'LOGIN'
                intersect
                select a.employee.email from Assignment a where a.role = LEAD
                """, String.class).getResultList();
        assertThat(both).containsExactly("ayse.yilmaz@corp.io");

        List<String> loginButNotEmployee = em.createQuery("""
                select l.actorEmail from AuditLog l
                except
                select e.email from Employee e
                """, String.class).getResultList();
        assertThat(loginButNotEmployee).containsExactly("ghost@corp.io");
    }

    @Test
    @DisplayName("Polimorfik sorgu: 'from Employee' alt sınıfları da getirir, gerçek tip Contractor olarak döner")
    void polymorphicQuery() {
        List<Employee> all = em.createQuery("select e from Employee e", Employee.class).getResultList();
        assertThat(all).hasSize(12);
        assertThat(all).filteredOn(e -> e instanceof Contractor).hasSize(2);

        List<Contractor> onlyContractors = em.createQuery("select c from Contractor c order by c.hourlyRate desc", Contractor.class)
                .getResultList();
        assertThat(onlyContractors).extracting(Contractor::getAgency).containsExactly("TechStaff", "CodeForce");
        assertThat(lastSql()).contains("emp_type='contractor'");
    }

    @Test
    @DisplayName("type() seçilebilir de: her satırın gerçek sınıfı")
    void selectType() {
        List<Object[]> rows = em.createQuery("select e.firstName, type(e) from Employee e where e.lastName in ('Acar', 'Kaya')",
                Object[].class).getResultList();
        assertThat(rows).extracting(r -> r[0] + ":" + ((Class<?>) r[1]).getSimpleName())
                .containsExactlyInAnyOrder("Gizem:Contractor", "Mehmet:Employee");
    }

    @Test
    @DisplayName("Tarih aritmetiği: tarih + süre (hireDate + 5 year)")
    void dateArithmetic() {
        List<Employee> vested = em.createQuery("select e from Employee e where e.hireDate + 5 year <= :today", Employee.class)
                .setParameter("today", LocalDate.of(2025, 1, 1))
                .getResultList();
        // 2020-01-01 ve öncesinde işe girenler
        assertThat(names(vested)).containsExactlyInAnyOrder("Ayşe", "Elif", "Deniz");
    }

    @Test
    @DisplayName("HQL 6 kolaylıkları: || ile birleştirme, left(), format(), cast(), fetch first")
    void hqlConveniences() {
        Object[] r = em.createQuery("""
                select e.firstName || ' ' || e.lastName,
                       left(e.lastName, 3),
                       format(e.hireDate as 'yyyy-MM'),
                       cast(e.salary as Integer)
                from Employee e
                order by e.salary desc nulls last
                fetch first 1 rows only
                """, Object[].class).getSingleResult();
        assertThat(r).containsExactly("Ayşe Yılmaz", "Yıl", "2018-03", 120000);
    }

    @Test
    @DisplayName("HQL taşınabilir ama dialect'in izin verdiği kadar: rollup PostgreSQL'de çalışır, H2'de Hibernate reddeder")
    void dialectLimits() {
        String rollup = """
                select e.department.code, sum(e.salary)
                from Employee e
                where e.department is not null
                group by rollup(e.department.code)
                """;
        if (isPostgres()) {
            List<Object[]> rolled = em.createQuery(rollup + " order by e.department.code nulls last", Object[].class).getResultList();
            assertThat(rolled).extracting(r -> r[0] + "=" + r[1])
                    .containsExactly("FIN=257000.00", "IT=373000.00", "MKT=150000.00", "null=780000.00"); // son satır genel toplam
        } else {
            assertThatThrownBy(() -> em.createQuery(rollup, Object[].class).getResultList())
                    .isInstanceOf(UnsupportedOperationException.class)
                    .hasMessageContaining("Summarization is not supported");
        }

        // Taşınabilir alternatif: UNION ALL (sıralama için derived table'a sarılmış)
        List<Object[]> rows = em.createQuery("""
                select x.code, x.total from (
                    select e.department.code as code, sum(e.salary) as total
                    from Employee e where e.department is not null group by e.department.code
                    union all
                    select 'TOTAL' as code, sum(e.salary) as total from Employee e where e.department is not null
                ) x
                order by x.code
                """, Object[].class).getResultList();
        assertThat(rows).extracting(r -> r[0] + "=" + r[1])
                .containsExactly("FIN=257000.00", "IT=373000.00", "MKT=150000.00", "TOTAL=780000.00");
    }
}
