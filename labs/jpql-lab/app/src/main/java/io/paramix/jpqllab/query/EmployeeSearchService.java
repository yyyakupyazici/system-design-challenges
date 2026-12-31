package io.paramix.jpqllab.query;

import io.paramix.jpqllab.domain.*;
import io.paramix.jpqllab.dto.EmployeeSearchCriteria;
import jakarta.persistence.EntityManager;
import jakarta.persistence.criteria.*;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

/**
 * Spring Data'sız, saf JPA Criteria API ile dinamik arama.
 * String birleştirerek JPQL kurmanın güvenli alternatifi: her değer parametre olarak bağlanır.
 * Aynı predicate'ler hem veri hem count sorgusu için kurulur (ayrı Root'lar üzerinde).
 */
@Service
@Transactional(readOnly = true)
public class EmployeeSearchService {

    private final EntityManager em;

    public EmployeeSearchService(EntityManager em) {
        this.em = em;
    }

    public Page<Employee> search(EmployeeSearchCriteria c, Pageable pageable) {
        CriteriaBuilder cb = em.getCriteriaBuilder();

        // --- veri sorgusu ---
        CriteriaQuery<Employee> q = cb.createQuery(Employee.class);
        Root<Employee> root = q.from(Employee.class);
        q.select(root).where(predicates(c, cb, q, root).toArray(Predicate[]::new));
        q.orderBy(pageable.getSort().stream()
                .map(o -> o.isAscending() ? cb.asc(root.get(o.getProperty())) : cb.desc(root.get(o.getProperty())))
                .toList());

        List<Employee> content = em.createQuery(q)
                .setFirstResult((int) pageable.getOffset())
                .setMaxResults(pageable.getPageSize())
                .getResultList();

        // --- count sorgusu: aynı filtreler, yeni bir root ---
        CriteriaQuery<Long> cq = cb.createQuery(Long.class);
        Root<Employee> countRoot = cq.from(Employee.class);
        cq.select(cb.count(countRoot)).where(predicates(c, cb, cq, countRoot).toArray(Predicate[]::new));
        long total = em.createQuery(cq).getSingleResult();

        return new PageImpl<>(content, pageable, total);
    }

    private List<Predicate> predicates(EmployeeSearchCriteria c, CriteriaBuilder cb,
                                       CommonAbstractCriteria query, Root<Employee> e) {
        List<Predicate> ps = new ArrayList<>();
        if (c.nameContains() != null && !c.nameContains().isBlank()) {
            String p = "%" + c.nameContains().toLowerCase() + "%";
            ps.add(cb.or(cb.like(cb.lower(e.get("firstName")), p), cb.like(cb.lower(e.get("lastName")), p)));
        }
        if (c.departmentCode() != null) {
            Join<Employee, Department> d = e.join("department");
            ps.add(cb.equal(d.get("code"), c.departmentCode()));
        }
        if (c.statuses() != null && !c.statuses().isEmpty()) {
            ps.add(e.get("status").in(c.statuses()));
        }
        if (c.minSalary() != null) ps.add(cb.ge(e.get("salary"), c.minSalary()));
        if (c.maxSalary() != null) ps.add(cb.le(e.get("salary"), c.maxSalary()));
        if (c.hiredAfter() != null) ps.add(cb.greaterThan(e.get("hireDate"), c.hiredAfter()));
        if (c.skill() != null) ps.add(cb.isMember(c.skill(), e.get("skills")));
        if (Boolean.TRUE.equals(c.onActiveProject())) {
            Subquery<Long> sub = query.subquery(Long.class);
            Root<Assignment> a = sub.from(Assignment.class);
            sub.select(cb.literal(1L)).where(
                    cb.equal(a.get("employee"), e),
                    cb.equal(a.get("project").get("status"), ProjectStatus.ACTIVE));
            ps.add(cb.exists(sub));
        }
        return ps;
    }
}
