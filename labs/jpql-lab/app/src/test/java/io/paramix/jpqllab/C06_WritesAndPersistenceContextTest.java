package io.paramix.jpqllab;

import io.paramix.jpqllab.domain.*;
import io.paramix.jpqllab.repository.EmployeeRepository;
import io.paramix.jpqllab.repository.ProjectRepository;
import io.paramix.jpqllab.support.SqlCapture;
import jakarta.persistence.FlushModeType;
import jakarta.persistence.LockModeType;
import jakarta.persistence.OptimisticLockException;
import jakarta.persistence.PersistenceException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.*;

/**
 * Bölüm 6 · docs/06-yazma-ve-persistence-context.md:
 * sorgu ile persistence context'in ilişkisi, auto flush, bulk UPDATE/DELETE/INSERT, @Version, kilitler, read-only.
 */
@DisplayName("06 · Yazma sorguları ve persistence context")
class C06_WritesAndPersistenceContextTest extends JpqlTestBase {

    @Autowired
    EmployeeRepository employees;

    @Autowired
    ProjectRepository projects;

    private static final String AYSE = "ayse.yilmaz@corp.io";

    @Test
    @DisplayName("Auto flush: bellekteki değişiklik sorguyu etkiliyorsa Hibernate sorgudan ÖNCE UPDATE atar")
    void autoFlushBeforeQuery() {
        Employee ayse = employee(AYSE);
        ayse.setSalary(new BigDecimal("999"));
        SqlCapture.clear();

        List<Employee> found = em.createQuery("select e from Employee e where e.salary = 999", Employee.class).getResultList();

        assertThat(found).containsExactly(ayse);
        assertThat(SqlCapture.statements()).hasSize(2);
        assertThat(SqlCapture.statements().get(0)).startsWith("update employees");
        assertThat(SqlCapture.statements().get(1)).startsWith("select");
    }

    @Test
    @DisplayName("Auto flush akıllıdır: sorgu başka tabloya bakıyorsa flush etmez")
    void autoFlushOnlyWhenTablesOverlap() {
        Employee ayse = employee(AYSE);
        ayse.setSalary(new BigDecimal("999"));
        SqlCapture.clear();

        em.createQuery("select p from Project p", Project.class).getResultList();
        assertThat(SqlCapture.statements()).noneMatch(s -> s.startsWith("update"));

        em.createQuery("select count(e) from Employee e", Long.class).getSingleResult();
        assertThat(SqlCapture.statements()).anyMatch(s -> s.startsWith("update employees"));
    }

    @Test
    @DisplayName("Kimlik garantisi: aynı satır aynı persistence context'te hep AYNI Java nesnesidir")
    void identityGuarantee() {
        Employee viaQuery = employee(AYSE);
        Employee viaFind = em.find(Employee.class, viaQuery.getId());
        Employee viaOtherQuery = em.createQuery("select e from Employee e where e.firstName = 'Ayşe'", Employee.class).getSingleResult();

        assertThat(viaFind).isSameAs(viaQuery).isSameAs(viaOtherQuery);
        assertThat(sqlCount()).isEqualTo(2); // find() DB'ye gitmedi, ama ikinci sorgu gitti
    }

    @Test
    @DisplayName("Persistence context kazanır: entity sorgusu DB'deki değeri değil bellekteki nesneyi döner; skaler sorgu DB'yi döner")
    void persistenceContextWins() {
        em.setFlushMode(FlushModeType.COMMIT); // auto flush kapalı: değişiklik DB'ye gitmesin
        Employee ayse = employee(AYSE);
        ayse.setSalary(new BigDecimal("999"));

        Employee again = em.createQuery("select e from Employee e where e.email = :m", Employee.class)
                .setParameter("m", AYSE).getSingleResult();
        BigDecimal dbValue = em.createQuery("select e.salary from Employee e where e.email = :m", BigDecimal.class)
                .setParameter("m", AYSE).getSingleResult();

        assertThat(again.getSalary()).isEqualByComparingTo("999");     // DB 120000 dedi ama nesne zaten yönetiliyordu
        assertThat(dbValue).isEqualByComparingTo("120000");
    }

    @Test
    @DisplayName("Bulk UPDATE persistence context'i atlar: bellekteki nesne eski kalır, refresh gerekir")
    void bulkUpdateBypassesPersistenceContext() {
        Employee ayse = employee(AYSE);

        int updated = em.createQuery("update Employee e set e.salary = e.salary * 1.10 where e.department.code = 'IT'")
                .executeUpdate();

        assertThat(updated).isEqualTo(5);                                // Murat da: null * 1.10 = null
        assertThat(ayse.getSalary()).isEqualByComparingTo("120000");    // bayat!
        em.refresh(ayse);
        assertThat(ayse.getSalary()).isEqualByComparingTo("132000");
    }

    @Test
    @DisplayName("Spring Data @Modifying(clearAutomatically): güncellemeden sonra context boşaltılır, eski nesneler detached olur")
    void modifyingClearsContext() {
        Employee ayse = employee(AYSE);

        int updated = employees.raiseSalaries("IT", new BigDecimal("1.10"));

        assertThat(updated).isEqualTo(5);
        assertThat(em.contains(ayse)).isFalse();                         // detached
        assertThat(employee(AYSE).getSalary()).isEqualByComparingTo("132000");
    }

    @Test
    @DisplayName("@Modifying(flushAutomatically): bekleyen değişiklik bulk UPDATE'ten önce yazılır, clear ile kaybolmaz")
    void modifyingFlushesFirst() {
        em.setFlushMode(FlushModeType.COMMIT); // Hibernate'in kendi auto flush'ı devrede olmasın; sadece Spring'inki çalışsın
        Employee zeynep = employee("zeynep.demir@corp.io");
        zeynep.setSalary(new BigDecimal("100000"));                    // henüz DB'de değil

        employees.raiseSalaries("IT", new BigDecimal("1.10"));

        // flushAutomatically olmasaydı: UPDATE 88000 üzerinden çalışır, clear de 100000'i çöpe atardı → 96800
        assertThat(employee("zeynep.demir@corp.io").getSalary()).isEqualByComparingTo("110000");
    }

    @Test
    @DisplayName("Bulk DELETE: cascade ve @PreRemove çalışmaz, FK kısıtı varsa DB reddeder")
    void bulkDelete() {
        int ghosts = em.createQuery("delete from AuditLog l where l.actorEmail = 'ghost@corp.io'").executeUpdate();
        assertThat(ghosts).isEqualTo(1);

        int legal = em.createQuery("delete from Department d where d.code = 'LEG'").executeUpdate();
        assertThat(legal).isEqualTo(1); // çalışanı yok, silinebildi

        assertThatThrownBy(() -> em.createQuery("delete from Department d where d.code = 'IT'").executeUpdate())
                .isInstanceOf(PersistenceException.class)
                .hasStackTraceContaining("constraint");
    }

    @Test
    @DisplayName("HQL INSERT ... SELECT ve INSERT ... VALUES")
    void insertStatements() {
        int bonuses = em.createQuery("""
                insert into AuditLog (actorEmail, action, createdAt)
                select e.email, 'BONUS', :now from Employee e where e.salary > 100000
                """).setParameter("now", LocalDateTime.of(2026, 12, 31, 12, 0)).executeUpdate();
        assertThat(bonuses).isEqualTo(2);

        int manual = em.createQuery("insert into AuditLog (actorEmail, action, createdAt) values ('ops@corp.io', 'MANUAL', :now)")
                .setParameter("now", LocalDateTime.of(2026, 12, 31, 12, 5)).executeUpdate();
        assertThat(manual).isEqualTo(1);

        assertThat(em.createQuery("select count(l) from AuditLog l", Long.class).getSingleResult()).isEqualTo(5 + 2 + 1);
    }

    @Test
    @DisplayName("@Version: entity üzerinden güncelleme version'ı artırır ve WHERE'e version koşulu ekler")
    void versionIncrementsOnDirtyUpdate() {
        Project pay = projects.findByCode("PAY").orElseThrow();
        assertThat(pay.getVersion()).isZero();

        pay.setStatus(ProjectStatus.ON_HOLD);
        em.flush();

        assertThat(pay.getVersion()).isEqualTo(1);
        assertThat(lastSql()).startsWith("update projects").contains("version=?").contains("where id=? and version=?");
    }

    @Test
    @DisplayName("Bulk UPDATE version'ı artırmaz; 'update versioned' artırır")
    void updateVersioned() {
        projects.changeStatus("CRM", ProjectStatus.ON_HOLD);
        assertThat(projects.findByCode("CRM").orElseThrow().getVersion()).isZero();

        projects.changeStatusVersioned("CRM", ProjectStatus.ACTIVE);
        assertThat(projects.findByCode("CRM").orElseThrow().getVersion()).isEqualTo(1);
    }

    @Test
    @DisplayName("Optimistic lock: başkası arada güncellediyse eski version'lı nesneyi kaydetmek reddedilir")
    void optimisticLockConflict() {
        Project stale = projects.findByCode("PAY").orElseThrow(); // version 0
        em.detach(stale);

        projects.changeStatusVersioned("PAY", ProjectStatus.COMPLETED); // "başka bir kullanıcı": version 1

        stale.setStatus(ProjectStatus.ON_HOLD);
        assertThatThrownBy(() -> em.merge(stale)).isInstanceOf(OptimisticLockException.class);
    }

    @Test
    @DisplayName("Pessimistic lock: @Lock(PESSIMISTIC_WRITE) → H2'de FOR UPDATE, PostgreSQL'de FOR NO KEY UPDATE")
    void pessimisticLock() {
        employees.lockByEmail(AYSE).orElseThrow();
        // PostgreSQL dialect'i daha hafif "for no key update" kullanır: satırı kilitler ama bu satıra FK ile bağlanan
        // başka tablolara insert'i engellemez
        assertThat(lastSql()).contains(isPostgres() ? "for no key update" : "for update");

        em.clear();
        SqlCapture.clear();
        Long id = em.createQuery("select e.id from Employee e where e.email = :m", Long.class).setParameter("m", AYSE).getSingleResult();
        em.find(Employee.class, id, LockModeType.PESSIMISTIC_WRITE);
        assertThat(lastSql()).contains(isPostgres() ? "for no key update" : "for update");
    }

    @Test
    @DisplayName("Read-only hint: dönen entity değiştirilse bile dirty checking yapılmaz, UPDATE atılmaz")
    void readOnlyHint() {
        List<Employee> onLeave = employees.readOnlyByStatus(EmployeeStatus.ON_LEAVE);
        onLeave.get(0).setSalary(new BigDecimal("1"));
        em.flush();

        assertThat(SqlCapture.statements()).noneMatch(s -> s.startsWith("update"));
    }
}
