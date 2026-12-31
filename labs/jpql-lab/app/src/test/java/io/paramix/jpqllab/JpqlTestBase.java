package io.paramix.jpqllab;

import io.paramix.jpqllab.data.SampleData;
import io.paramix.jpqllab.domain.Employee;
import io.paramix.jpqllab.query.EmployeeSearchService;
import io.paramix.jpqllab.query.ReportQueries;
import io.paramix.jpqllab.support.SqlCapture;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;

import java.util.List;

/**
 * Tüm bölüm testlerinin tabanı.
 * - @DataJpaTest: sadece JPA katmanı + bellek içi H2, her test kendi transaction'ında çalışır ve sonunda rollback edilir.
 * - Her testten önce örnek veri yüklenir, persistence context temizlenir ve SQL sayacı sıfırlanır.
 *   Böylece "kaç SQL atıldı" sorusunun cevabı sadece testin kendi yaptığı işi gösterir.
 */
@DataJpaTest
// Gömülü veritabanıyla değiştirme: application.yml'deki datasource'u kullan (varsayılan H2, 'postgres' profilinde PostgreSQL)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({ReportQueries.class, EmployeeSearchService.class})
public abstract class JpqlTestBase {

    @Autowired
    protected EntityManager em;

    @Autowired
    protected EntityManagerFactory emf;

    @BeforeEach
    void seed() {
        SampleData.load(em);
        em.flush();
        reset();
    }

    /** Persistence context'i boşalt ve sayaçları sıfırla: sonraki ölçüm temiz başlasın. */
    protected void reset() {
        em.clear();
        SqlCapture.clear();
        stats().clear();
    }

    protected Statistics stats() {
        return emf.unwrap(SessionFactory.class).getStatistics();
    }

    /** Bu testte veritabanına giden SQL sayısı. */
    protected int sqlCount() {
        return SqlCapture.count();
    }

    protected String lastSql() {
        return SqlCapture.last().toLowerCase();
    }

    protected Employee employee(String email) {
        return em.createQuery("select e from Employee e where e.email = :email", Employee.class)
                .setParameter("email", email)
                .getSingleResult();
    }

    /** Testler varsayılan olarak H2'de, -Dspring.profiles.active=postgres ile PostgreSQL'de çalışır. */
    protected boolean isPostgres() {
        return emf.getProperties().getOrDefault("hibernate.dialect", "").toString().contains("PostgreSQL")
                || emf.unwrap(SessionFactory.class).getSessionFactoryOptions().getServiceRegistry()
                .requireService(org.hibernate.engine.jdbc.env.spi.JdbcEnvironment.class)
                .getDialect() instanceof org.hibernate.dialect.PostgreSQLDialect;
    }

    protected static List<String> names(List<? extends Employee> employees) {
        return employees.stream().map(Employee::getFirstName).toList();
    }
}
