package com.example.viewdemo.controller;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;

/**
 * Demo amaçlı: kaynak tabloya kalem ekler.
 * Bu, materialized view'i bayatlatmak için kullanılır. Yenilenene kadar
 * /api/urun-ozet eski değeri döner.
 */
@RestController
@RequestMapping("/api/siparis-kalemleri")
public class SiparisKalemiController {

    private final JdbcTemplate jdbcTemplate;

    public SiparisKalemiController(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public void ekle(@RequestBody KalemIstegi istek) {
        jdbcTemplate.update(
                "INSERT INTO siparis_kalemleri (siparis_id, urun, adet, birim_fiyat) VALUES (?, ?, ?, ?)",
                istek.siparisId(), istek.urun(), istek.adet(), istek.birimFiyat());
    }

    public record KalemIstegi(Long siparisId, String urun, Integer adet, BigDecimal birimFiyat) {
    }
}
