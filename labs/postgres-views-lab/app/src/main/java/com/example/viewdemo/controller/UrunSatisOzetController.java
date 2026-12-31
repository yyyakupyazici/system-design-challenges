package com.example.viewdemo.controller;

import com.example.viewdemo.entity.UrunSatisOzet;
import com.example.viewdemo.repository.UrunSatisOzetRepository;
import com.example.viewdemo.service.MaterializedViewService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/urun-ozet")
public class UrunSatisOzetController {

    private final UrunSatisOzetRepository repository;
    private final MaterializedViewService materializedViewService;

    public UrunSatisOzetController(UrunSatisOzetRepository repository,
                                   MaterializedViewService materializedViewService) {
        this.repository = repository;
        this.materializedViewService = materializedViewService;
    }

    /** Materialized view'den okur. Yenilenene kadar eski veri döner. */
    @GetMapping
    public List<UrunSatisOzet> listele() {
        return repository.findAllByOrderByToplamCiroDesc();
    }

    /** Materialized view'i hemen yeniler. */
    @PostMapping("/yenile")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void yenile() {
        materializedViewService.yenile();
    }
}
