package io.paramix.jpqllab.web;

import io.paramix.jpqllab.support.SqlCapture;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import jakarta.persistence.Tuple;
import jakarta.persistence.TupleElement;
import org.hibernate.Session;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.*;

/**
 * Serbest JPQL/HQL çalıştırıp sonucu ve Hibernate'in ürettiği SQL'i birlikte döner.
 * Sadece okuma: SELECT/FROM/WITH ile başlamayan sorgu reddedilir, işlem read-only açılır
 * ve her durumda rollback edilir. Bu bir öğrenme aracı, üretimde böyle bir uç nokta açma.
 */
@Service
public class PlaygroundService {

    private static final Set<String> ALLOWED_START = Set.of("select", "from", "with");
    private static final int MAX_ROWS = 200;

    private final EntityManager em;
    private final TransactionTemplate readOnlyTx;

    public PlaygroundService(EntityManager em, PlatformTransactionManager txManager) {
        this.em = em;
        this.readOnlyTx = new TransactionTemplate(txManager);
        this.readOnlyTx.setReadOnly(true);
    }

    public PlaygroundResult run(String jpql, Map<String, Object> params, Integer maxResults) {
        String first = jpql.stripLeading().split("\\s+", 2)[0].toLowerCase(Locale.ROOT);
        if (!ALLOWED_START.contains(first)) {
            throw new IllegalArgumentException("Playground sadece okuma sorgularını çalıştırır (select / from / with)");
        }
        int limit = Math.min(maxResults == null ? 50 : maxResults, MAX_ROWS);

        return readOnlyTx.execute(status -> {
            status.setRollbackOnly();
            em.unwrap(Session.class).setDefaultReadOnly(true);
            SqlCapture.clear();
            long start = System.nanoTime();

            Query query = em.createQuery(jpql);
            if (params != null) params.forEach(query::setParameter);
            List<?> raw = query.setMaxResults(limit).getResultList();

            long elapsedMicros = (System.nanoTime() - start) / 1_000;
            List<Object> rows = raw.stream().map(PlaygroundService::toJson).toList();
            return new PlaygroundResult(jpql, SqlCapture.statements(), rows.size(), rows, elapsedMicros);
        });
    }

    /** Entity'leri lazy alanları tetiklemeden göstermek için toString'e indirger. */
    private static Object toJson(Object value) {
        if (value == null) return null;
        if (value instanceof Object[] arr) return Arrays.stream(arr).map(PlaygroundService::toJson).toList();
        if (value instanceof Tuple t) {
            Map<String, Object> m = new LinkedHashMap<>();
            int i = 0;
            for (TupleElement<?> el : t.getElements()) {
                m.put(el.getAlias() != null ? el.getAlias() : "col" + i, toJson(t.get(i)));
                i++;
            }
            return m;
        }
        if (value.getClass().isAnnotationPresent(Entity.class)
                || (value.getClass().getSuperclass() != null && value.getClass().getSuperclass().isAnnotationPresent(Entity.class))) {
            return value.toString();
        }
        return value;
    }

    public record PlaygroundResult(String jpql, List<String> sql, int rowCount, List<Object> rows, long elapsedMicros) {
    }
}
