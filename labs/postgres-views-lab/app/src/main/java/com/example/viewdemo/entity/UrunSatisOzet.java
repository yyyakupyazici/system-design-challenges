package com.example.viewdemo.entity;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import org.hibernate.annotations.Immutable;

import java.math.BigDecimal;

/**
 * {@code urun_satis_ozet} MATERIALIZED VIEW'ine eşlenir.
 * Veri, {@code REFRESH MATERIALIZED VIEW} çalışana kadar eski kalır.
 */
@Entity
@Immutable
@Table(name = "urun_satis_ozet")
@Getter
public class UrunSatisOzet {

    @Id
    private String urun;
    private Long toplamAdet;
    private BigDecimal toplamCiro;
}
