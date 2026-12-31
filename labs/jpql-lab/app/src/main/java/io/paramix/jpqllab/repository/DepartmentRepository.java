package io.paramix.jpqllab.repository;

import io.paramix.jpqllab.domain.Department;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;

public interface DepartmentRepository extends JpaRepository<Department, Long> {

    Optional<Department> findByCode(String code);

    @EntityGraph(attributePaths = "employees")
    Optional<Department> findWithEmployeesByCode(String code);

    // Hiç çalışanı olmayan departmanlar: koleksiyon üzerinde IS EMPTY
    @Query("select d from Department d where d.employees is empty")
    List<Department> findEmpty();
}
