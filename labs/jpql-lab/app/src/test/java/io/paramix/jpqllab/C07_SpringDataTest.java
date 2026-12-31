package io.paramix.jpqllab;

import io.paramix.jpqllab.domain.Employee;
import io.paramix.jpqllab.domain.EmployeeStatus;
import io.paramix.jpqllab.dto.EmployeeNameView;
import io.paramix.jpqllab.dto.EmployeeSearchCriteria;
import io.paramix.jpqllab.dto.EmployeeSummary;
import io.paramix.jpqllab.query.EmployeeSearchService;
import io.paramix.jpqllab.repository.DepartmentRepository;
import io.paramix.jpqllab.repository.EmployeeRepository;
import io.paramix.jpqllab.support.SqlCapture;
import org.hibernate.Hibernate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.*;
import org.springframework.data.jpa.domain.Specification;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static io.paramix.jpqllab.repository.EmployeeSpecs.*;
import static org.assertj.core.api.Assertions.*;

/** Bölüm 7 · docs/07-spring-data-jpa.md: derived query, @Query, named query, projection, EntityGraph, sayfalama, Specification, Criteria. */
@DisplayName("07 · Spring Data JPA ile JPQL")
class C07_SpringDataTest extends JpqlTestBase {

    @Autowired
    EmployeeRepository employees;

    @Autowired
    DepartmentRepository departments;

    @Autowired
    EmployeeSearchService search;

    @Test
    @DisplayName("Derived query: metot adı JPQL'e çevrilir (department.code → join)")
    void derivedQueries() {
        assertThat(employees.findByEmail("elif.sahin@corp.io")).map(Employee::getFirstName).contains("Elif");

        List<Employee> itActive = employees.findByDepartmentCodeAndStatusOrderBySalaryDesc("IT", EmployeeStatus.ACTIVE);
        assertThat(names(itActive)).containsExactlyInAnyOrder("Ayşe", "Mehmet", "Zeynep", "Murat");
        assertThat(lastSql()).contains("join departments").contains("order by");

        assertThat(names(employees.findBySalaryBetween(new BigDecimal("90000"), new BigDecimal("110000"))))
                .containsExactlyInAnyOrder("Elif", "Mehmet", "Deniz");
        assertThat(names(employees.findByLastNameStartingWithIgnoreCase("y"))).containsExactlyInAnyOrder("Ayşe", "Murat");
        assertThat(names(employees.findByDepartmentIsNull())).containsExactly("Kerem");
        assertThat(employees.countByStatus(EmployeeStatus.ACTIVE)).isEqualTo(10);
        assertThat(employees.existsByEmail("ghost@corp.io")).isFalse();
    }

    @Test
    @DisplayName("TUZAK: NULL sıralaması veritabanına göre değişir; Spring Data Sort.nullsLast() da her yerde çalışmaz")
    void topNAndNullOrdering() {
        List<Employee> top3 = employees.findTop3ByOrderBySalaryDesc();
        if (isPostgres()) {
            // PostgreSQL DESC'te NULL'ları en başa koyar: "en çok kazananlar" maaşı olmayan contractor'lar çıkar
            assertThat(names(top3).subList(0, 2)).containsExactlyInAnyOrder("Murat", "Gizem");
        } else {
            // H2 DESC'te NULL'ları sona koyar
            assertThat(names(top3)).containsExactly("Ayşe", "Elif", "Mehmet");
        }
        // Sort.Order.nullsLast(): Criteria tabanlı sorgularda (findAll(Sort), derived) Hibernate 6.6 bunu desteklemiyor...
        Sort nullsLast = Sort.by(Sort.Order.desc("salary").nullsLast());
        assertThatThrownBy(() -> employees.findAll(nullsLast))
                .isInstanceOf(UnsupportedOperationException.class)
                .hasMessageContaining("Null Precedence");

        // ...@Query (JPQL string) tabanlı sorguda ise Spring Data "nulls last"u ORDER BY'a ekler, Hibernate de
        // veritabanı gerektiriyorsa SQL'e yazar (H2'de DESC zaten NULL'ları sona koyduğu için yazmaz)
        SqlCapture.clear();
        List<Employee> page = employees.pageWithDepartment(PageRequest.of(0, 3, nullsLast)).getContent();
        assertThat(names(page)).containsExactly("Ayşe", "Elif", "Mehmet");
        if (isPostgres()) assertThat(SqlCapture.statements().get(0)).contains("desc nulls last");

        // En açık çözüm: NULL sırasını JPQL'in kendisine yaz
        List<Employee> safe = em.createQuery("select e from Employee e order by e.salary desc nulls last", Employee.class)
                .setMaxResults(3).getResultList();
        assertThat(names(safe)).containsExactly("Ayşe", "Elif", "Mehmet");
    }

    @Test
    @DisplayName("@NamedQuery: 'Employee.findHighEarners' adı metot adıyla eşleşir, başlangıçta derlenir")
    void namedQuery() {
        assertThat(names(employees.findHighEarners(new BigDecimal("100000")))).containsExactly("Ayşe", "Elif");
    }

    @Test
    @DisplayName("@Query + JOIN FETCH: departman da aynı sorguda yüklenir")
    void queryWithJoinFetch() {
        List<Employee> it = employees.findWithDepartmentByDeptCode("IT");
        it.forEach(e -> e.getDepartment().getName());
        assertThat(it).hasSize(5);
        assertThat(sqlCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("@Query + constructor expression: DTO listesi")
    void dtoProjection() {
        List<EmployeeSummary> list = employees.summariesEarningMoreThan(new BigDecimal("90000"));
        assertThat(list).extracting(EmployeeSummary::department).containsExactly("Bilgi Teknolojileri", "Finans", "Bilgi Teknolojileri");
    }

    @Test
    @DisplayName("Interface projection: Spring Data sadece getter'lardaki kolonları seçer")
    void interfaceProjection() {
        List<EmployeeNameView> fin = employees.findByDepartmentCodeOrderByFirstName("FIN");
        assertThat(fin).extracting(EmployeeNameView::getFirstName).containsExactly("Burak", "Elif", "Selin");
        assertThat(lastSql()).contains("first_name").contains("last_name").doesNotContain("salary").doesNotContain("hire_date");
    }

    @Test
    @DisplayName("Dinamik projection: aynı metot, çağıranın seçtiği tip")
    void dynamicProjection() {
        assertThat(employees.findByStatus(EmployeeStatus.ON_LEAVE, EmployeeNameView.class))
                .extracting(EmployeeNameView::getLastName).containsExactly("Öztürk");
        assertThat(employees.findByStatus(EmployeeStatus.TERMINATED, Employee.class))
                .extracting(Employee::getFirstName).containsExactly("Selin");
    }

    @Test
    @DisplayName("@EntityGraph: JOIN FETCH yazmadan ilişkileri yükle")
    void entityGraph() {
        List<Employee> list = employees.findBySalaryGreaterThanOrderBySalaryDesc(new BigDecimal("80000"));
        assertThat(list).hasSize(5);
        list.forEach(e -> {
            assertThat(Hibernate.isInitialized(e.getDepartment())).isTrue();
            if (e.getManager() != null) e.getManager().getFirstName();
        });
        assertThat(sqlCount()).isEqualTo(1);

        reset();
        var it = departments.findWithEmployeesByCode("IT").orElseThrow();
        assertThat(Hibernate.isInitialized(it.getEmployees())).isTrue();
        assertThat(it.getEmployees()).hasSize(5);
    }

    @Test
    @DisplayName("Page: veri sorgusu + ayrı count sorgusu = 2 SQL")
    void paging() {
        Page<Employee> page = employees.pageWithDepartment(PageRequest.of(0, 5, Sort.by(Sort.Direction.ASC, "hireDate")));

        assertThat(page.getTotalElements()).isEqualTo(12);
        assertThat(page.getTotalPages()).isEqualTo(3);
        assertThat(names(page.getContent())).containsExactly("Elif", "Ayşe", "Deniz", "Mehmet", "Zeynep");
        assertThat(sqlCount()).isEqualTo(2);
        assertThat(SqlCapture.statements().get(1)).contains("count(");
    }

    @Test
    @DisplayName("Keyset (seek) sayfalama: Window + ScrollPosition, OFFSET yok, 'son gördüğümden sonrası'")
    void keysetScrolling() {
        List<String> seen = new ArrayList<>();
        Window<Employee> window = employees.findFirst4ByOrderByHireDateDescIdAsc(ScrollPosition.keyset());
        int windows = 1;
        seen.addAll(names(window.getContent()));
        while (window.hasNext()) {
            SqlCapture.clear();
            window = employees.findFirst4ByOrderByHireDateDescIdAsc(window.positionAt(window.size() - 1));
            assertThat(lastSql()).doesNotContain("offset").contains("hire_date<?");
            seen.addAll(names(window.getContent()));
            windows++;
        }
        assertThat(seen).hasSize(12).doesNotHaveDuplicates().startsWith("Gizem", "Murat", "Kerem");
        assertThat(windows).isEqualTo(3);
    }

    @Test
    @DisplayName("TUZAK: keyset sıralama kolonu NULL olabiliyorsa satırlar kaybolabilir (hangi satırlar, DB'ye bağlı)")
    void keysetOnNullableColumn() {
        List<String> seen = new ArrayList<>();
        Window<Employee> window = employees.findFirst4ByOrderBySalaryDescIdAsc(ScrollPosition.keyset());
        seen.addAll(names(window.getContent()));
        while (window.hasNext()) {
            window = employees.findFirst4ByOrderBySalaryDescIdAsc(window.positionAt(window.size() - 1));
            seen.addAll(names(window.getContent()));
        }
        if (isPostgres()) {
            // NULL'lar DESC'te başta: ilk pencereye girdiler, kayıp yok. Ama son satır NULL olsaydı sonrası kaybolurdu.
            assertThat(seen).hasSize(12).startsWith("Murat", "Gizem");
        } else {
            // NULL'lar sonda: "salary < ?" NULL için hiçbir zaman TRUE değil, Murat ve Gizem hiç gelmez
            assertThat(seen).hasSize(10).doesNotContain("Murat", "Gizem");
        }
    }

    @Test
    @DisplayName("Specification: küçük filtreleri birleştir; null filtre yok sayılır")
    void specifications() {
        Specification<Employee> spec = Specification.allOf(
                inDepartment("IT"),
                salaryBetween(new BigDecimal("80000"), null),
                hasSkill("java"),
                nameContains(null),         // null → filtre yok
                statusIn(Set.of()));         // boş → filtre yok

        List<Employee> result = employees.findAll(spec, Sort.by(Sort.Direction.DESC, "salary"));
        assertThat(names(result)).containsExactly("Ayşe", "Mehmet", "Zeynep");

        long busy = employees.count(Specification.allOf(onActiveProject(), statusIn(Set.of(EmployeeStatus.ACTIVE))));
        assertThat(busy).isEqualTo(6);
    }

    @Test
    @DisplayName("Saf Criteria API: dinamik arama + sayfalama + aynı filtrelerle count")
    void criteriaApiSearch() {
        var criteria = new EmployeeSearchCriteria(null, "IT", null, new BigDecimal("80000"), null, null, "java", true);
        Page<Employee> page = search.search(criteria, PageRequest.of(0, 2, Sort.by(Sort.Direction.DESC, "salary")));

        assertThat(page.getTotalElements()).isEqualTo(3);
        assertThat(names(page.getContent())).containsExactly("Ayşe", "Mehmet");

        Page<Employee> everyone = search.search(EmployeeSearchCriteria.empty(), PageRequest.of(0, 50));
        assertThat(everyone.getTotalElements()).isEqualTo(12);
    }

    @Test
    @DisplayName("Native query: SQL olduğu gibi gider (tablo/kolon adları), sonuç Object[]")
    void nativeQuery() {
        List<Object[]> rows = employees.topSalariesNative(3);
        assertThat(rows).extracting(r -> r[0]).containsExactly("Ayşe", "Elif", "Mehmet");
        assertThat(lastSql()).contains("from employees e").contains("limit");
    }
}
