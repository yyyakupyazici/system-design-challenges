package com.example.viewdemo.entity;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import org.hibernate.annotations.Immutable;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * {@code siparis_toplamlari} view'ine eşlenir (JOIN + GROUP BY içeren normal view).
 */
@Entity
@Immutable
@Table(name = "siparis_toplamlari")
@Getter
public class SiparisToplam {

    @Id
    private Long siparisId;
    private String musteri;
    private LocalDate tarih;
    private String durum;
    private BigDecimal toplamTutar;
}
