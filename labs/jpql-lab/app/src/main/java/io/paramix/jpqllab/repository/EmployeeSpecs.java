package io.paramix.jpqllab.repository;

import io.paramix.jpqllab.domain.*;
import jakarta.persistence.criteria.*;
import org.springframework.data.jpa.domain.Specification;

import java.math.BigDecimal;
import java.util.Collection;

/**
 * Spring Data Specification: Criteria API parçalarını birleştirilebilir küçük filtrelere böler.
 * null dönen Specification "filtre yok" demektir, and()/or() onu yok sayar.
 */
public final class EmployeeSpecs {

    private EmployeeSpecs() {
    }

    public static Specification<Employee> nameContains(String text) {
        if (text == null || text.isBlank()) return null;
        String pattern = "%" + text.toLowerCase() + "%";
        return (root, query, cb) -> cb.or(
                cb.like(cb.lower(root.get("firstName")), pattern),
                cb.like(cb.lower(root.get("lastName")), pattern));
    }

    public static Specification<Employee> inDepartment(String code) {
        if (code == null) return null;
        return (root, query, cb) -> cb.equal(root.join("department").get("code"), code);
    }

    public static Specification<Employee> statusIn(Collection<EmployeeStatus> statuses) {
        if (statuses == null || statuses.isEmpty()) return null;
        return (root, query, cb) -> root.get("status").in(statuses);
    }

    public static Specification<Employee> salaryBetween(BigDecimal min, BigDecimal max) {
        if (min == null && max == null) return null;
        return (root, query, cb) -> {
            Path<BigDecimal> salary = root.get("salary");
            if (min == null) return cb.le(salary, max);
            if (max == null) return cb.ge(salary, min);
            return cb.between(salary, min, max);
        };
    }

    public static Specification<Employee> hasSkill(String skill) {
        if (skill == null) return null;
        // MEMBER OF karşılığı: element collection'a join
        return (root, query, cb) -> cb.isMember(skill, root.<java.util.Set<String>>get("skills"));
    }

    /** EXISTS subquery: satır çoğaltmadan "en az bir aktif projesi olan". */
    public static Specification<Employee> onActiveProject() {
        return (root, query, cb) -> {
            Subquery<Long> sub = query.subquery(Long.class);
            Root<Assignment> a = sub.from(Assignment.class);
            sub.select(cb.literal(1L)).where(
                    cb.equal(a.get("employee"), root),
                    cb.equal(a.get("project").get("status"), ProjectStatus.ACTIVE));
            return cb.exists(sub);
        };
    }
}
