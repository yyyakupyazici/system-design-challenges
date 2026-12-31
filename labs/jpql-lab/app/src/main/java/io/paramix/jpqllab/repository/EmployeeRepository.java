package io.paramix.jpqllab.repository;

import io.paramix.jpqllab.domain.Employee;
import io.paramix.jpqllab.domain.EmployeeStatus;
import io.paramix.jpqllab.dto.EmployeeNameView;
import io.paramix.jpqllab.dto.EmployeeSummary;
import jakarta.persistence.LockModeType;
import jakarta.persistence.QueryHint;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

/**
 * Spring Data JPA'nın JPQL üretme ve çalıştırma yolları, tek arayüzde.
 * Her metot başlangıçta doğrulanır: yanlış bir alan adı ya da bozuk @Query uygulamayı açtırmaz.
 */
public interface EmployeeRepository extends JpaRepository<Employee, Long>, JpaSpecificationExecutor<Employee> {

    // ---------- 1. Metot adından türetilen sorgular (derived queries) ----------

    Optional<Employee> findByEmail(String email);

    // Nokta yerine iç içe özellik: department.code → "join department d where d.code = ?"
    List<Employee> findByDepartmentCodeAndStatusOrderBySalaryDesc(String deptCode, EmployeeStatus status);

    List<Employee> findBySalaryBetween(BigDecimal min, BigDecimal max);

    List<Employee> findByLastNameStartingWithIgnoreCase(String prefix);

    List<Employee> findTop3ByOrderBySalaryDesc();

    List<Employee> findByDepartmentIsNull();

    long countByStatus(EmployeeStatus status);

    boolean existsByEmail(String email);

    // ---------- 2. @NamedQuery: Employee üzerindeki "Employee.findHighEarners" ile eşleşir ----------

    List<Employee> findHighEarners(@Param("minSalary") BigDecimal minSalary);

    // ---------- 3. @Query ile elle JPQL ----------

    @Query("""
           select e from Employee e
           join fetch e.department d
           where d.code = :code
           order by e.salary desc
           """)
    List<Employee> findWithDepartmentByDeptCode(@Param("code") String code);

    // DTO projection: entity yönetilmez, sadece 3 kolon okunur
    @Query("""
           select new io.paramix.jpqllab.dto.EmployeeSummary(
                  concat(e.firstName, ' ', e.lastName), d.name, e.salary)
           from Employee e join e.department d
           where e.salary > :min
           order by e.salary desc
           """)
    List<EmployeeSummary> summariesEarningMoreThan(@Param("min") BigDecimal min);

    // Interface projection (metot adından türetilmiş + closed projection)
    List<EmployeeNameView> findByDepartmentCodeOrderByFirstName(String code);

    // Dinamik projection: dönüş tipini çağıran seçer
    <T> List<T> findByStatus(EmployeeStatus status, Class<T> type);

    // ---------- 4. EntityGraph: JOIN FETCH yazmadan ilişkiyi yükle ----------

    @EntityGraph(attributePaths = {"department", "manager"})
    List<Employee> findBySalaryGreaterThanOrderBySalaryDesc(BigDecimal salary);

    // ---------- 5. Sayfalama ----------

    // ManyToOne fetch + sayfalama güvenli. countQuery'yi ayrı vermek fetch'siz, hızlı bir count sağlar.
    @Query(value = "select e from Employee e left join fetch e.department",
           countQuery = "select count(e) from Employee e")
    Page<Employee> pageWithDepartment(Pageable pageable);

    // Keyset (seek) sayfalama: OFFSET yerine "son gördüğüm değerden sonrası". Sıralama kolonları NULL olmamalı.
    Window<Employee> findFirst4ByOrderByHireDateDescIdAsc(ScrollPosition position);

    // Aynısı NULL olabilen bir kolonla: tuzağı göstermek için
    Window<Employee> findFirst4ByOrderBySalaryDescIdAsc(ScrollPosition position);

    // ---------- 6. Yazma: bulk UPDATE ----------

    // flushAutomatically: önce bekleyen değişiklikleri yaz; clearAutomatically: sonra persistence context'i boşalt
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update Employee e set e.salary = e.salary * :factor where e.department.code = :code")
    int raiseSalaries(@Param("code") String deptCode, @Param("factor") BigDecimal factor);

    // ---------- 7. Kilit ve hint'ler ----------

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from Employee e where e.email = :email")
    Optional<Employee> lockByEmail(@Param("email") String email);

    @QueryHints({
            @QueryHint(name = org.hibernate.jpa.HibernateHints.HINT_READ_ONLY, value = "true"),
            @QueryHint(name = org.hibernate.jpa.HibernateHints.HINT_FETCH_SIZE, value = "100")
    })
    @Query("select e from Employee e where e.status = :status")
    List<Employee> readOnlyByStatus(@Param("status") EmployeeStatus status);

    // ---------- 8. Native query: JPQL yetmediğinde ----------

    @Query(value = """
                   select e.first_name, e.last_name, e.salary
                   from employees e
                   where e.salary is not null
                   order by e.salary desc
                   limit :n
                   """, nativeQuery = true)
    List<Object[]> topSalariesNative(@Param("n") int n);
}
