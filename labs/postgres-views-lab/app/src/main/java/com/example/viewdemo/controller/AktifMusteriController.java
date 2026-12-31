package com.example.viewdemo.controller;

import com.example.viewdemo.entity.AktifMusteri;
import com.example.viewdemo.repository.AktifMusteriRepository;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/aktif-musteriler")
public class AktifMusteriController {

    private final AktifMusteriRepository repository;

    public AktifMusteriController(AktifMusteriRepository repository) {
        this.repository = repository;
    }

    /** aktif_musteriler view'inden okur. */
    @GetMapping
    public List<AktifMusteri> listele() {
        return repository.findAll();
    }
}
