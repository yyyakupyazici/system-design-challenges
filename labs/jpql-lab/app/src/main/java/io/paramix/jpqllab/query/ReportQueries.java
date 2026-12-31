package io.paramix.jpqllab.query;

import io.paramix.jpqllab.dto.DepartmentStats;
import io.paramix.jpqllab.dto.SalaryRank;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Tuple;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;

/**
 * Raporlama sorguları: aggregation, window function, CTE, recursive CTE, derived table, set operation.
 * Window function, CTE, FROM içinde subquery ve UNION standart JPQL'de YOK; bunlar Hibernate 6 HQL.
 * Hepsi yine de veritabanından bağımsız: Hibernate dialect'e göre SQL üretir.
 */
@Repository
@Transactional(readOnly = true)
public class ReportQueries {

    private final EntityManager em;

    public ReportQueries(EntityManager em) {
        this.em = em;
    }

    /** GROUP BY + HAVING + constructor expression. LEFT JOIN: çalışanı olmayan departman da gelir. */
    public List<DepartmentStats> departmentStats(long minHeadcount) {
        return em.createQuery("""
                select new io.paramix.jpqllab.dto.DepartmentStats(
                       d.name, count(e), coalesce(sum(e.salary), 0), avg(e.salary), max(e.salary))
                from Department d
                left join d.employees e
                group by d.name
                having count(e) >= :min
                order by count(e) desc, d.name
                """, DepartmentStats.class)
                .setParameter("min", minHeadcount)
                .getResultList();
    }

    /** Window function: departman içi sıra ve departman ortalaması, satırları gruplamadan. */
    public List<SalaryRank> salaryRanks() {
        return em.createQuery("""
                select new io.paramix.jpqllab.dto.SalaryRank(
                       concat(e.firstName, ' ', e.lastName),
                       d.name,
                       e.salary,
                       dense_rank() over (partition by d.id order by e.salary desc),
                       cast(avg(e.salary) over (partition by d.id) as BigDecimal))
                from Employee e join e.department d
                where e.salary is not null
                order by d.name, e.salary desc
                """, SalaryRank.class)
                .getResultList();
    }

    /** Derived table (FROM içinde subquery) + window: her departmanın en çok kazanan N kişisi. */
    public List<Tuple> topEarnersPerDepartment(int n) {
        return em.createQuery("""
                select r.fullName as fullName, r.dept as dept, r.salary as salary
                from (
                    select concat(e.firstName, ' ', e.lastName) as fullName,
                           e.department.name as dept,
                           e.salary as salary,
                           row_number() over (partition by e.department.id order by e.salary desc) as rn
                    from Employee e
                    where e.salary is not null and e.department is not null
                ) r
                where r.rn <= :n
                order by r.dept, r.salary desc
                """, Tuple.class)
                .setParameter("n", n)
                .getResultList();
    }

    /**
     * CTE (WITH): ara sonuçları isimlendir, zincirle, sonra entity'lerle birleştir.
     * İkinci CTE birinciyi kullanıyor. Not: "where ph.total > (select avg(x.total) from projectHours x)"
     * şeklindeki skaler subquery H2 dialect'inde emüle edilemiyor; iki CTE her yerde çalışıyor.
     */
    public List<Tuple> projectLoadAboveAverage() {
        return em.createQuery("""
                with projectHours as (
                    select a.project.id as projectId, sum(a.hours) as total
                    from Assignment a
                    group by a.project.id
                ),
                average as (
                    select avg(x.total) as avgTotal from projectHours x
                )
                select p.code as code, ph.total as total
                from Project p
                join projectHours ph on ph.projectId = p.id
                join average av on ph.total > av.avgTotal
                order by ph.total desc
                """, Tuple.class)
                .getResultList();
    }

    /** Recursive CTE: bir yöneticinin altındaki tüm hiyerarşi (doğrudan + dolaylı), derinliğiyle. */
    public List<Tuple> orgChartUnder(String managerEmail) {
        return em.createQuery("""
                with chain as (
                    select e.id as id, e.firstName as name, 0 as depth
                    from Employee e
                    where e.email = :email
                    union all
                    select r.id as id, r.firstName as name, c.depth + 1 as depth
                    from Employee r
                    join chain c on r.manager.id = c.id
                )
                select c.name as name, c.depth as depth
                from chain c
                order by c.depth, c.name
                """, Tuple.class)
                .setParameter("email", managerEmail)
                .getResultList();
    }

    /**
     * UNION: iki farklı kaynaktan tek bir "kişi listesi".
     * DİKKAT: HQL'de "... union select ... order by x" yazarsan ORDER BY sadece SON sorguya bağlanır
     * (SQL: "union (select ... order by 1)"). Bütün sonucu sıralamak için birleşimi derived table'a sar.
     */
    public List<String> everyoneWhoLoggedInOrLeadsAProject() {
        return em.createQuery("""
                select x.email from (
                    select l.actorEmail as email from AuditLog l where l.action = 'LOGIN'
                    union
                    select a.employee.email as email from Assignment a where a.role = LEAD
                ) x
                order by x.email
                """, String.class)
                .getResultList();
    }

    /** CASE WHEN ile koşullu aggregation (pivot): departman başına proje durum sayıları. */
    public List<Object[]> projectStatusPivot() {
        return em.createQuery("""
                select d.code,
                       sum(case when p.status = ACTIVE then 1 else 0 end),
                       sum(case when p.status = COMPLETED then 1 else 0 end),
                       sum(case when p.status in (PLANNED, ON_HOLD) then 1 else 0 end)
                from Department d left join d.projects p
                group by d.code
                order by d.code
                """, Object[].class)
                .getResultList();
    }

    public BigDecimal totalPayroll() {
        return em.createQuery("select coalesce(sum(e.salary), 0) from Employee e", BigDecimal.class)
                .getSingleResult();
    }
}
