package com.example.viewdemo.entity;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import org.hibernate.annotations.Immutable;

import java.time.LocalDate;

/**
 * {@code aktif_musteriler} view'ine eşlenir.
 * {@code @Immutable}: Hibernate bu entity'ye yazma yapmaz, yalnızca okur.
 */
@Entity
@Immutable
@Table(name = "aktif_musteriler")
@Getter
public class AktifMusteri {

    @Id
    private Long id;
    private String ad;
    private String email;
    private LocalDate olusturma;
}
