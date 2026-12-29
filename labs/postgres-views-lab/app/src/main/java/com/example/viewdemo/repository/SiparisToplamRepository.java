package com.example.viewdemo.repository;

import com.example.viewdemo.entity.SiparisToplam;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface SiparisToplamRepository extends JpaRepository<SiparisToplam, Long> {

    List<SiparisToplam> findByDurumOrderByToplamTutarDesc(String durum);

    List<SiparisToplam> findAllByOrderByToplamTutarDesc();
}
