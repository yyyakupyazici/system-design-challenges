package com.example.viewdemo.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * Materialized view yenileme işlemleri.
 * CONCURRENTLY: yenileme sırasında okuma engellenmez (benzersiz indeks gerekir).
 */
@Service
public class MaterializedViewService {

    private static final Logger log = LoggerFactory.getLogger(MaterializedViewService.class);

    private final JdbcTemplate jdbcTemplate;

    public MaterializedViewService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Scheduled(cron = "${app.refresh.cron}")
    public void zamanlanmisYenileme() {
        yenile();
    }

    public void yenile() {
        long baslangic = System.currentTimeMillis();
        jdbcTemplate.execute("REFRESH MATERIALIZED VIEW CONCURRENTLY urun_satis_ozet");
        log.info("urun_satis_ozet yenilendi ({} ms)", System.currentTimeMillis() - baslangic);
    }
}
