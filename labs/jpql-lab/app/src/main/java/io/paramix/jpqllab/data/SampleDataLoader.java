package io.paramix.jpqllab.data;

import jakarta.persistence.EntityManager;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Uygulama açılınca (veritabanı boşsa) örnek veriyi yükler. Testler veriyi kendileri yükler. */
@Component
public class SampleDataLoader implements ApplicationRunner {

    private final EntityManager em;

    public SampleDataLoader(EntityManager em) {
        this.em = em;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        Long count = em.createQuery("select count(d) from Department d", Long.class).getSingleResult();
        if (count == 0) {
            SampleData.load(em);
        }
    }
}
