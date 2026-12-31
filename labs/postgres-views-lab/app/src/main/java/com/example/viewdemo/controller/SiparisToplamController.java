package com.example.viewdemo.controller;

import com.example.viewdemo.entity.SiparisToplam;
import com.example.viewdemo.repository.SiparisToplamRepository;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/siparis-toplamlari")
public class SiparisToplamController {

    private final SiparisToplamRepository repository;

    public SiparisToplamController(SiparisToplamRepository repository) {
        this.repository = repository;
    }

    /**
     * siparis_toplamlari view'inden okur.
     * Her istekte view'in sorgusu çalışır, sonuç her zaman güncel.
     */
    @GetMapping
    public List<SiparisToplam> listele(@RequestParam(required = false) String durum) {
        if (durum == null) {
            return repository.findAllByOrderByToplamTutarDesc();
        }
        return repository.findByDurumOrderByToplamTutarDesc(durum);
    }
}
